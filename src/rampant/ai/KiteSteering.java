package rampant.ai;

import arc.*;
import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.core.*;
import mindustry.entities.*;
import mindustry.entities.bullet.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.game.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Дальнобойный против турели: встаёт там, где сам достаёт, а она нет, и расстреливает издалека.
 * Так же издалека снимаются силовые щиты: сперва купол общим огнём, потом, пока он лежит, сам проектор.
 * Что бить, решается дважды в секунду, а шаг делается каждый тик.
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
    /** Что обстреливаем: турель; купол щита (целясь в проектор посередине); сам проектор. */
    private static final byte turretMode = 0, domeMode = 1, projectorMode = 2;
    /** Какие орудия считать: любые; только проходящие сквозь купол; только гаснущие в нём. */
    private static final byte anyGun = 0, pierceGun = 1, absorbGun = 2;

    private final Brain brain;
    /** Турели, по которым долго не было толку: позиция -> до какого времени к ней не подходить. */
    private final IntFloatMap banned = new IntFloatMap();
    private final Domes domes = new Domes();
    /** Позиция выбранной цели; -1 - обстреливать некого. */
    private int pos = -1;
    private byte mode;
    private float standX, standY, decideTimer, bestHealth, futile;
    private boolean approaching;
    /** Пытался ли на последнем ходу куда-то идти: стоящий на позиции не застрял. */
    boolean walking;

    KiteSteering(Brain brain){
        this.brain = brain;
    }

    /** Дальность по земле с поправкой на то, где на корпусе висит оружие; 0 - стрелять по земле нечем. */
    static float reach(Unit unit){
        return reach(unit, anyGun, false);
    }

    /** То же, но с осколками: докуда юнит может навредить постройке. */
    static float kiteReach(Unit unit){
        return reach(unit, anyGun, true);
    }

    private static float reach(Unit unit, byte guns, boolean frags){
        boolean facing = turnsToTarget(unit);
        float best = 0f;
        var weapons = unit.type.weapons;
        for(int i = 0; i < weapons.size; i++){
            Weapon weapon = weapons.get(i);
            if(!hitsGround(weapon) || (guns != anyGun && pierces(weapon) != (guns == pierceGun))) continue;
            //от точки крепления до цели может быть дальше, чем от середины юнита. Повёрнутому носом к
            //цели мешает только оружие позади середины, а корпусу, живущему своей жизнью, - любой вынос
            float offset = facing ? Math.max(0f, -weapon.y) : Mathf.len(weapon.x, weapon.y);
            float range = guns == absorbGun ? flight(weapon) : weapon.range();
            best = Math.max(best, range - offset + (frags ? burst(weapon) : 0f));
        }
        return best;
    }

    /**
     * Докуда снаряд вправду долетает. У части артиллерии (крепость) записанная дальность больше полёта:
     * по постройке это прикрывает взрыв, а в купол недолетевший снаряд просто не попадает.
     */
    static float flight(Weapon weapon){
        BulletType bullet = weapon.bullet;
        if(bullet.speed < 0.01f || bullet.spawnUnit != null) return weapon.range();
        float travel = Mathf.zero(bullet.drag) ? bullet.speed * bullet.lifetime
            : bullet.speed * (1f - Mathf.pow(1f - bullet.drag, bullet.lifetime)) / bullet.drag;
        return Math.min(weapon.range(), travel);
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

    /** Проходит ли выстрел сквозь силовой щит: лазеры и лучи он не ловит, а рельса бьёт мгновенно. */
    static boolean pierces(Weapon weapon){
        return !weapon.bullet.absorbable || weapon.bullet instanceof RailBulletType;
    }

    /** Сколько прочности щита в секунду снимает юнит: гаснущий снаряд тратит только свой прямой урон. */
    static float shieldPower(Unit unit){
        float power = 0f;
        var weapons = unit.type.weapons;
        for(int i = 0; i < weapons.size; i++){
            Weapon weapon = weapons.get(i);
            if(!hitsGround(weapon) || pierces(weapon)) continue;
            power += weapon.bullet.damage * weapon.bullet.shieldDamageMultiplier
                * weapon.shoot.shots * 60f / weapon.reload;
        }
        return power * unit.damageMultiplier() * state.rules.unitDamage(unit.team) * unit.reloadMultiplier;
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

    /** Постройка, которую сейчас обстреливаем, или null. */
    @Nullable Building aim(Unit unit){
        if(pos < 0) return null;
        Building build = world.build(pos);
        return valid(unit, build, mode) ? build : null;
    }

    /** Купол, по которому сейчас бьём, или null. */
    @Nullable ForceProjector.ForceBuild dome(Unit unit){
        return mode == domeMode && aim(unit) instanceof ForceProjector.ForceBuild dome ? dome : null;
    }

    private static boolean valid(Unit unit, Building build, byte mode){
        if(build == null || !build.isValid() || build.team == unit.team || build.team == Team.derelict) return false;
        if(mode == turretMode) return build instanceof BaseTurret.BaseTurretBuild;
        if(!(build instanceof ForceProjector.ForceBuild dome)) return false;
        //упавший купол - уже не цель, а поднявшийся закрывает свой проектор от всего, кроме пробивающего
        return mode == domeMode ? Domes.up(dome)
            : !Domes.up(dome) || reach(unit, pierceGun, false) >= KiteRules.longRange;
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
            float outer = mode == domeMode && turret instanceof ForceProjector.ForceBuild dome
                ? ShieldRules.breakOuter(reach(unit, absorbGun, false), dome.realRadius())
                : KiteRules.outer(kiteReach(unit), turret.block.size * tilesize);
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

    /** Что убывает от толкового обстрела: у купола - прочность щита, у остального - здоровье. */
    private static float toughness(Building build, byte mode){
        return mode == domeMode && build instanceof ForceProjector.ForceBuild dome ? Domes.left(dome) : build.health;
    }

    /** Есть ли толк от обстрела. @return false - цели давно не убывает, оставляем её в покое */
    private boolean progress(Building target){
        float now = toughness(target, mode);
        if(now < bestHealth - 0.5f){
            bestHealth = now;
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
        boolean shields = brain.uses(Tactic.shields);
        //короткий пробивающий луч токсопида не в счёт: сквозь щит издалека бьют ворон и омура
        float piercing = shields ? reach(unit, pierceGun, false) : 0f;
        boolean through = piercing >= KiteRules.longRange;
        if(shields) domes.find(unit.team);
        else domes.clear();
        //ядро уже на мушке - оно важнее любых турелей. Одни осколки не в счёт: ими его не взять
        Building core = unit.closestEnemyCore();
        if(core != null && unit.within(core, direct + core.block.size * tilesize / 2f)
            && (through || !domes.covered(core.x, core.y))){
            drop();
            return;
        }

        boolean recon = Core.settings.getBool(Brain.setRecon, false);
        if(shields && siege(unit, intel, recon, ward, direct, through ? piercing : 0f)) return;
        float best = Float.MAX_VALUE, bestX = 0f, bestY = 0f;
        Building chosen = null;
        boolean stay = false;
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo info = intel.turrets.get(i);
            if(recon && !info.seen) continue;
            float distance = unit.dst(info.x, info.y);
            //грубый отсев до поиска постройки: самые крупные турели - 5 клеток
            if(distance > reach + KiteRules.approach + 5f * tilesize) continue;

            boolean current = mode == turretMode && info.pos == pos, armed = info.dpsGround > 0f;
            float score = current ? (armed ? -1f : idlePenalty - 1f) : distance + (armed ? 0f : idlePenalty);
            if(score >= best) continue;

            Building build = world.build(info.pos);
            if(!valid(unit, build, turretMode) || banned.get(info.pos, 0f) > Time.time) continue;
            //под куполом турель не достать: выстрелы погаснут на нём же
            if(!through && domes.covered(info.x, info.y)) continue;
            float size = build.block.size * tilesize;
            if(!KiteRules.canSnipe(reach, info.range, unit.hitSize, size)
                || distance > KiteRules.outer(reach, size) + KiteRules.approach) continue;
            if(!plant(brain.mines, unit, intel, recon, info, reach, direct, size, current && approaching)) continue;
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
        take(chosen, turretMode, bestX, bestY, stay);
    }

    private void take(Building chosen, byte as, float x, float y, boolean stay){
        if(chosen.pos() != pos || as != mode){
            pos = chosen.pos();
            mode = as;
            bestHealth = toughness(chosen, as);
            futile = 0f;
        }
        standX = x;
        standY = y;
        approaching = !stay;
    }

    /**
     * Щиты. Сквозь купол пробивающий бьёт прямо по проектору; лежащий или обесточенный щит добивают
     * все, кто достаёт; по стоящему куполу бьют, только когда вместе перекрывают его восстановление.
     *
     * @param piercing дальность пробивающего орудия; 0 - такого нет
     * @return true - цель выбрана
     */
    private boolean siege(Unit unit, Intel intel, boolean recon, @Nullable Unit ward, float direct, float piercing){
        float absorbing = reach(unit, absorbGun, false), power = shieldPower(unit);
        Seq<Building> found = domes.list();
        ForceProjector.ForceBuild chosen = null;
        byte as = turretMode;
        float best = Float.MAX_VALUE, bestX = 0f, bestY = 0f;
        boolean stay = false;
        for(int i = 0; i < found.size; i++){
            ForceProjector.ForceBuild dome = (ForceProjector.ForceBuild)found.get(i);
            boolean current = mode != turretMode && dome.pos() == pos;
            float distance = unit.dst(dome), score = current ? -1f : distance;
            if(score >= best || banned.get(dome.pos(), 0f) > Time.time) continue;

            boolean up = Domes.up(dome), laser = up && piercing > 0f;
            float shot = up ? piercing : direct, size = dome.block.size * tilesize;
            byte kind;
            float outer, stand;
            if(shot > 0f){
                kind = projectorMode;
                outer = ShieldRules.directOuter(shot, size);
                stand = ShieldRules.directStand(shot, size);
            }else if(power > 0f && absorbing > 0f){
                kind = domeMode;
                outer = ShieldRules.breakOuter(absorbing, dome.realRadius());
                stand = ShieldRules.breakStand(absorbing, dome.realRadius());
            }else{
                continue;
            }
            if(distance > outer + KiteRules.approach
                || !plantAt(brain.mines, unit, intel, recon, dome.x, dome.y, outer, stand, current && approaching, laser)) continue;
            if(ward != null && !spot.within(ward.x, ward.y, current ? KiteRules.leash * leashSlack : KiteRules.leash)){
                continue;
            }

            best = score;
            chosen = dome;
            as = kind;
            bestX = spot.x;
            bestY = spot.y;
            stay = spot.epsilonEquals(unit.x, unit.y, 0.01f);
        }
        if(chosen == null) return false;
        if(as == domeMode){
            //заявляем свой огонь по ближайшему щиту, даже пока одни: так и набирается нужное число
            brain.shields.offer(chosen.pos(), unit.id, power, Time.time);
            if(!ShieldRules.enough(brain.shields.total(chosen.pos(), Time.time), Domes.regen(chosen),
                mode == domeMode && chosen.pos() == pos)) return false;
        }
        take(chosen, as, bestX, bestY, stay);
        return true;
    }

    /** Откуда бить по щиту: не дальше outer от проектора и вне огня стреляющих турелей. Точка - в spot. */
    private static boolean plantAt(Mines mines, Unit unit, Intel intel, boolean recon, float x, float y, float outer, float stand,
                                   boolean settling, boolean laser){
        boolean here = unit.dst(x, y) <= outer && !covered(unit, intel, recon, unit.x, unit.y, null)
            && open(unit, unit.x, unit.y, x, y, laser);
        if(here && (!settling || unit.dst(x, y) <= stand + arriveRadius)){
            spot.set(unit.x, unit.y);
            return true;
        }

        float base = Angles.angle(x, y, unit.x, unit.y);
        for(float angle : angles){
            spot.trns(base + angle, stand).add(x, y);
            if(!covered(unit, intel, recon, spot.x, spot.y, null)
                && DirectPath.passable(mines, unit, World.toTile(spot.x), World.toTile(spot.y))
                && DirectPath.clear(mines, unit, spot.x, spot.y) && open(unit, spot.x, spot.y, x, y, laser)) return true;
        }
        if(!here) return false;
        spot.set(unit.x, unit.y);
        return true;
    }

    /** Луч останавливают стены, поглощающие лазеры; навесному и прочему огню они не помеха. */
    private static boolean open(Unit unit, float fromX, float fromY, float x, float y, boolean laser){
        return !laser || Damage.findAbsorber(unit.team, fromX, fromY, x, y) == null;
    }

    /**
     * Ищет, откуда бить эту турель, и кладёт точку в spot. Сам обстреливаемый может оказаться и внутри
     * её радиуса (тогда он отходит), но под другой стреляющей турелью позицию не занимают вовсе.
     *
     * @param settling уже идёт на позицию: пусть дойдёт до середины полосы, а не встанет на краю
     */
    private static boolean plant(Mines mines, Unit unit, Intel intel, boolean recon, TurretInfo info, float reach, float direct,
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
                && DirectPath.passable(mines, unit, World.toTile(spot.x), World.toTile(spot.y))
                && DirectPath.clear(mines, unit, spot.x, spot.y)) return true;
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
