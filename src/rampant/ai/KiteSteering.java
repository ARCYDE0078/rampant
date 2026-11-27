package rampant.ai;

import arc.*;
import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.core.*;
import mindustry.entities.bullet.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Дальнобойный против турели: встаёт там, где сам достаёт, а она нет, и расстреливает издалека.
 * Какую турель бить, решается дважды в секунду, а шаг делается каждый тик.
 */
final class KiteSteering{
    private static final float decideTicks = 30f;
    /** Насколько дальше поводка саппорт ещё держится уже выбранной позиции. */
    private static final float leashSlack = 1.25f;
    /** Ближе этого к выбранной точке считаем, что пришли; ближе slowRadius подходим медленнее. */
    private static final float arriveRadius = 6f, slowRadius = 24f;
    /** Если прямо по радиусу не встать (стена, вода, другая турель), пробуем точки сбоку. */
    private static final float[] angles = {0f, 30f, -30f, 60f, -60f};
    /** Корабль и танк пятиться не умеют: едут, только развернувшись в нужную сторону хотя бы настолько. */
    private static final float turnTolerance = 45f;
    /** Незанятая турель (без патронов или питания) берётся, только если стреляющей рядом нет. */
    private static final float idlePenalty = 100000f;
    private static final Vec2 spot = new Vec2(), move = new Vec2();

    private final Brain brain;
    /** Турели, по которым долго не было толку: позиция -> до какого времени к ней не подходить. */
    private final IntFloatMap banned = new IntFloatMap();
    /** Позиция выбранной турели; -1 - обстреливать некого. */
    private int pos = -1;
    private float standX, standY, decideTimer, bestHealth, futile;
    private boolean approaching;
    /** Пытался ли на последнем ходу куда-то идти: стоящий на позиции не застрял. */
    boolean walking;

    KiteSteering(Brain brain){
        this.brain = brain;
    }

    /** Дальность по земле с поправкой на то, где на корпусе висит оружие; 0 - стрелять по земле нечем. */
    static float reach(Unit unit){
        return reach(unit, false);
    }

    /** То же, но с осколками: докуда юнит может навредить постройке. */
    static float kiteReach(Unit unit){
        return reach(unit, true);
    }

    private static float reach(Unit unit, boolean frags){
        boolean facing = turnsToTarget(unit);
        float best = 0f;
        var weapons = unit.type.weapons;
        for(int i = 0; i < weapons.size; i++){
            Weapon weapon = weapons.get(i);
            if(!hitsGround(weapon)) continue;
            //от точки крепления до цели может быть дальше, чем от середины юнита. Повёрнутому носом к
            //цели мешает только оружие позади середины, а корпусу, живущему своей жизнью, - любой вынос
            float offset = facing ? Math.max(0f, -weapon.y) : Mathf.len(weapon.x, weapon.y);
            best = Math.max(best, weapon.range() - offset + (frags ? burst(weapon) : 0f));
        }
        return best;
    }

    /** На сколько осколки этого орудия достают дальше него самого. */
    static float burst(Weapon weapon){
        BulletType bullet = weapon.bullet;
        if(bullet.fragBullet == null) return 0f;
        return KiteRules.burst(bullet.fragBullets, bullet.fragRandomSpread, bullet.fragBullet.range);
    }

    /** Самая большая дальность орудия по земле, как она записана в характеристиках. */
    private static float gunRange(Unit unit){
        float best = 0f;
        var weapons = unit.type.weapons;
        for(int i = 0; i < weapons.size; i++){
            if(hitsGround(weapons.get(i))) best = Math.max(best, weapons.get(i).range());
        }
        return best;
    }

    static boolean hitsGround(Weapon weapon){
        return weapon.controllable && weapon.aiControllable && !weapon.noAttack && weapon.bullet.collidesGround;
    }

    private static boolean turnsToTarget(Unit unit){
        return unit.type.omniMovement || unit instanceof Mechc;
    }

    /** Есть ли среди бьющих по земле неповоротное оружие: тогда к цели надо стоять носом. */
    private static boolean fixedGun(Unit unit){
        var weapons = unit.type.weapons;
        for(int i = 0; i < weapons.size; i++){
            if(hitsGround(weapons.get(i)) && !weapons.get(i).rotate) return true;
        }
        return false;
    }

    /** Турель, которую сейчас обстреливаем, или null. */
    @Nullable Building aim(Unit unit){
        if(pos < 0) return null;
        Building build = world.build(pos);
        return valid(unit, build) ? build : null;
    }

    private static boolean valid(Unit unit, Building build){
        return build instanceof BaseTurret.BaseTurretBuild && build.isValid() && build.team != unit.team
            && build.team != mindustry.game.Team.derelict;
    }

    void drop(){
        pos = -1;
        walking = approaching = false;
    }

    /**
     * @param ward опекаемый саппорта, от которого нельзя отрываться, или null
     * @return true - ход сделан (подходим, отходим или стоим и стреляем); false - обстреливать некого
     */
    boolean step(AIController ai, Unit unit, @Nullable Unit ward){
        walking = false;
        Building turret = aim(unit);
        decideTimer -= Time.delta;
        //цель только что разрушена - следующую выбираем сразу
        if(decideTimer <= 0f || (pos >= 0 && turret == null)){
            decideTimer = decideTicks;
            decide(unit, ward);
            turret = aim(unit);
        }
        if(turret == null){
            drop();
            return false;
        }

        if(approaching){
            float left = unit.dst(standX, standY);
            if(left <= arriveRadius){
                approaching = false;
            }else{
                walking = true;
                move.set(standX - unit.x, standY - unit.y).setLength(ai.prefSpeed() * Math.min(1f, left / slowRadius));
                drive(unit, move);
            }
        }

        if(turnsToTarget(unit)){
            //на подходе издалека смотрим по ходу, а с расстояния выстрела уже на цель
            float outer = KiteRules.outer(kiteReach(unit), turret.block.size * tilesize);
            if(!walking || unit.within(turret, outer)) unit.lookAt(turret);
            else if(unit.moving()) unit.lookAt(unit.vel().angle());
        }else if(!walking && fixedGun(unit)){
            unit.lookAt(turret);
        }

        if(!walking && !progress(turret)) return false;
        //стоящий неподалёку от точки сбора считается пришедшим - отряд не ждёт его впустую
        if(ai instanceof SquadMember member) brain.squads.hold(member, unit, true, false);
        return true;
    }

    private static void drive(Unit unit, Vec2 movement){
        if(!turnsToTarget(unit)){
            float angle = movement.angle();
            unit.lookAt(angle);
            //иначе корабль на отходе сперва заехал бы носом вперёд прямо под турель
            if(!Angles.within(unit.rotation, angle, turnTolerance)) return;
        }
        unit.movePref(movement);
    }

    /** Есть ли толк от обстрела. @return false - здоровье турели давно не падает, оставляем её в покое */
    private boolean progress(Building turret){
        if(turret.health < bestHealth - 0.5f){
            bestHealth = turret.health;
            futile = 0f;
            return true;
        }
        futile += Time.delta;
        if(futile < KiteRules.futileTicks) return true;
        banned.put(pos, Time.time + KiteRules.banTicks);
        drop();
        decideTimer = 0f;
        return false;
    }

    /** Выбирает турель и место для стрельбы: сначала уже выбранную, потом ближайшую стреляющую. */
    private void decide(Unit unit, @Nullable Unit ward){
        Intel intel = brain.intel(unit.team);
        if(!KiteRules.longRange(gunRange(unit)) || intel == null){
            drop();
            return;
        }
        float direct = reach(unit), reach = kiteReach(unit);
        //ядро уже на мушке - оно важнее любых турелей. Одни осколки не в счёт: ими его не взять
        Building core = unit.closestEnemyCore();
        if(core != null && unit.within(core, direct + core.block.size * tilesize / 2f)){
            drop();
            return;
        }

        boolean recon = Core.settings.getBool(Brain.setRecon, false);
        float best = Float.MAX_VALUE, bestX = 0f, bestY = 0f;
        Building chosen = null;
        boolean stay = false;
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo info = intel.turrets.get(i);
            if(recon && !info.seen) continue;
            float distance = unit.dst(info.x, info.y);
            //грубый отсев до поиска постройки: самые крупные турели - 5 клеток
            if(distance > reach + KiteRules.approach + 5f * tilesize) continue;

            boolean current = info.pos == pos, armed = info.dpsGround > 0f;
            float score = current ? (armed ? -1f : idlePenalty - 1f) : distance + (armed ? 0f : idlePenalty);
            if(score >= best) continue;

            Building build = world.build(info.pos);
            if(!valid(unit, build) || banned.get(info.pos, 0f) > Time.time) continue;
            float size = build.block.size * tilesize;
            if(!KiteRules.canSnipe(reach, info.range, unit.hitSize, size)
                || distance > KiteRules.outer(reach, size) + KiteRules.approach) continue;
            if(!plant(unit, intel, recon, info, reach, direct, size, current && approaching)) continue;
            //саппорт ради обстрела далеко от опекаемого не уходит; уже выбранную позицию бросает
            //не сразу, а то метался бы на краю поводка
            if(ward != null && !spot.within(ward.x, ward.y, current ? KiteRules.leash * leashSlack : KiteRules.leash)){
                continue;
            }

            best = score;
            chosen = build;
            bestX = spot.x;
            bestY = spot.y;
            stay = spot.epsilonEquals(unit.x, unit.y, 0.01f);
        }

        if(chosen == null){
            drop();
            return;
        }
        if(chosen.pos() != pos){
            pos = chosen.pos();
            bestHealth = chosen.health;
            futile = 0f;
        }
        standX = bestX;
        standY = bestY;
        approaching = !stay;
    }

    /**
     * Ищет, откуда бить эту турель, и кладёт точку в spot. Сам обстреливаемый может оказаться и внутри
     * её радиуса (тогда он отходит), но под другой стреляющей турелью позицию не занимают вовсе.
     *
     * @param settling уже идёт на позицию: пусть дойдёт до середины полосы, а не встанет на краю
     */
    private static boolean plant(Unit unit, Intel intel, boolean recon, TurretInfo info, float reach, float direct,
                                 float size, boolean settling){
        if(covered(unit, intel, recon, unit.x, unit.y, info)) return false;

        float distance = unit.dst(info.x, info.y);
        float inner = KiteRules.inner(info.range, unit.hitSize), outer = KiteRules.outer(reach, size);
        float stand = KiteRules.stand(reach, direct, info.range, unit.hitSize, size);
        //дальше самих снарядов (осколками) не стоят, пока можно подойти ближе
        boolean inBand = distance >= inner && distance <= Math.min(outer, Math.max(KiteRules.outer(direct, size), stand));
        if(inBand && (!settling || Math.abs(distance - stand) <= arriveRadius)){
            spot.set(unit.x, unit.y);
            return true;
        }

        float base = Angles.angle(info.x, info.y, unit.x, unit.y);
        for(float angle : angles){
            spot.trns(base + angle, stand).add(info.x, info.y);
            if(!covered(unit, intel, recon, spot.x, spot.y, info)
                && DirectPath.passable(unit, World.toTile(spot.x), World.toTile(spot.y))
                && DirectPath.clear(unit, spot.x, spot.y)) return true;
        }
        if(!inBand) return false;
        spot.set(unit.x, unit.y);
        return true;
    }

    /** Достаёт ли в эту точку какая-нибудь стреляющая турель, кроме обстреливаемой. */
    private static boolean covered(Unit unit, Intel intel, boolean recon, float x, float y, TurretInfo except){
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo other = intel.turrets.get(i);
            if(other == except || !(other.dpsGround > 0f) || (recon && !other.seen)) continue;
            float radius = KiteRules.danger(other.range, unit.hitSize);
            float dx = x - other.x, dy = y - other.y;
            if(dx * dx + dy * dy < radius * radius) return true;
        }
        return false;
    }
}
