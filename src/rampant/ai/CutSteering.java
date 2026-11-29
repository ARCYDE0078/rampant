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
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Навесная артиллерия против подвоза: встаёт там, откуда достаёт конвейер или трубу, по которым что-то
 * идёт к турели, а саму её по возможности не подпускает, и бьёт, пока цепь цела. Что ломать, решается
 * дважды в секунду, а шаг делается каждый тик.
 */
final class CutSteering{
    private static final float decideTicks = 30f;
    /** Ближе этого к выбранной точке считаем, что пришли; ближе slowRadius подходим медленнее. */
    private static final float arriveRadius = 6f, slowRadius = 24f;
    /** С каких сторон от участка примеряем место, считая от стороны, где юнит сейчас. */
    private static final float[] angles = {0f, 30f, -30f, 60f, -60f, 100f, -100f, 140f, -140f, 180f};
    /** Через сколько проверять огонь по дороге к месту. */
    private static final float sampleStep = tilesize * 2f;
    /** Насколько выбранный участок выгоднее прочих: без этого юнит метался бы между соседними. */
    private static final float keepBonus = 48f;
    private static final Vec2 spot = new Vec2(), trial = new Vec2(), move = new Vec2();

    private final Brain brain;
    /** Участки, по которым долго не было толку: позиция -> до какого времени к ним не подходить. */
    private final IntFloatMap banned = new IntFloatMap();
    private final Domes domes = new Domes();
    /** Ближайшие участки этого решения и меньше чего их оценка не бывает, по возрастанию. */
    private final IntSeq near = new IntSeq();
    private final FloatSeq bounds = new FloatSeq();
    private @Nullable Feeders.Feeder chosen;
    private float standX, standY, decideTimer, bestHealth, futile;
    /** Самый сильный огонь по дороге к примеренному месту и на нём; прибавка к оценке за него. */
    private float risk, penalty;
    private boolean approaching;
    /** Пытался ли на последнем ходу куда-то идти: стоящий на позиции не застрял. */
    boolean walking;
    /** Занят ли вражеским юнитом: тогда прицел на подвоз не навязываем. */
    boolean engaged;

    CutSteering(Brain brain){
        this.brain = brain;
    }

    /** Годится ли юнит ломать подвоз: см. {@link CutRules#eligible}. */
    static boolean eligible(Unit unit){
        if(unit.isFlying()) return false;
        boolean lobs = true, air = false;
        float range = 0f;
        var weapons = unit.type.weapons;
        for(int i = 0; i < weapons.size; i++){
            Weapon weapon = weapons.get(i);
            BulletType bullet = weapon.bullet;
            if(!weapon.controllable || !weapon.aiControllable || weapon.noAttack) continue;
            air |= bullet.collidesAir && bullet.damage + bullet.splashDamage > 0f;
            if(!bullet.collidesGround) continue;
            lobs &= bullet.scaleLife && !bullet.collides && bullet.splashDamage > 0f && !bullet.killShooter;
            range = Math.max(range, weapon.range());
        }
        return CutRules.eligible(lobs, air, range);
    }

    /** Участок подвоза, который сейчас ломаем, или null. */
    @Nullable Building aim(Unit unit){
        return chosen != null && valid(unit, chosen) ? chosen.build : null;
    }

    private static boolean valid(Unit unit, Feeders.Feeder feeder){
        return feeder.build.team != unit.team && feeder.build.team != Team.derelict && feeder.intact();
    }

    void drop(){
        chosen = null;
        walking = approaching = false;
    }

    /**
     * @param picked кого игра выбрала целью: вражеский юнит в пределах выстрела важнее подвоза
     * @return true - ход сделан (подходим или стоим и ломаем); false - ломать нечего или пока незачем
     */
    boolean step(AIController ai, Unit unit, @Nullable Teamc picked){
        walking = false;
        Building target = aim(unit);
        decideTimer -= Time.delta;
        //участок разрушен (или цепь за ним) - следующий выбираем сразу
        if(decideTimer <= 0f || (chosen != null && target == null)){
            decideTimer = decideTicks;
            decide(ai, unit);
            target = aim(unit);
        }
        if(target == null){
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
                KiteSteering.drive(unit, move);
            }
        }

        float reach = KiteSteering.reach(unit);
        Unit foe = picked instanceof Unit other && !Units.invalidateTarget(other, unit.team, unit.x, unit.y, reach)
            ? other : null;
        engaged = foe != null;
        //орудие неповоротное: уже достающий смотрит на цель, даже пока подбирается к месту поудобнее
        if(foe != null && (!walking || KiteSteering.turnsToTarget(unit))){
            unit.lookAt(Predict.intercept(unit, foe, unit.type.weapons.first().bullet));
        }else if(!walking || (KiteSteering.turnsToTarget(unit) && unit.within(target, reach))){
            unit.lookAt(target);
        }else if(KiteSteering.turnsToTarget(unit) && unit.moving()){
            unit.lookAt(unit.vel().angle());
        }

        //пока отвлёкся на врага, участок не считается неуязвимым
        if(!walking && foe == null && !progress(target)) return false;
        //стоящий неподалёку от точки сбора считается пришедшим - отряд не ждёт его впустую
        if(ai instanceof SquadMember member) brain.squads.hold(member, unit, true, false);
        return true;
    }

    /** Есть ли толк от обстрела. @return false - здоровья давно не убывает, оставляем участок в покое */
    private boolean progress(Building target){
        if(target.health < bestHealth - 0.5f){
            bestHealth = target.health;
            futile = 0f;
            return true;
        }
        futile += Time.delta;
        if(futile < KiteRules.futileTicks) return true;
        banned.put(target.pos(), Time.time + KiteRules.banTicks);
        drop();
        decideTimer = 0f;
        return false;
    }

    private void decide(AIController ai, Unit unit){
        Intel intel = brain.intel(unit.team);
        if(intel == null || !(ai instanceof SquadMember member)){
            drop();
            return;
        }
        float reach = KiteSteering.reach(unit);
        domes.find(unit.team);
        //ядро уже на мушке - оно важнее любого конвейера
        Building core = unit.closestEnemyCore();
        if(core != null && unit.within(core, reach + core.block.size * tilesize / 2f) && !domes.covered(core.x, core.y)){
            drop();
            return;
        }

        boolean recon = Core.settings.getBool(Brain.setRecon, false);
        Seq<Feeders.Feeder> list = intel.feeders.list(intel, recon);
        Building current = aim(unit);
        shortlist(unit, list, reach, current);
        if(near.isEmpty()){
            drop();
            return;
        }

        FireDiscs fire = intel.groundFire();
        int toughness = brain.squads.toughnessFor(member, unit);
        boolean underFire = SquadRules.dangerous(fire.at(unit.x, unit.y), toughness);
        boolean gathering = brain.squads.gathering(member, unit), rallies = brain.squads.rallies(member, unit);
        Feeders.Feeder best = null;
        float bestScore = Float.MAX_VALUE, bestX = 0f, bestY = 0f;
        boolean stay = false;
        for(int i = 0; i < near.size; i++){
            if(bounds.get(i) >= bestScore) break;
            Feeders.Feeder feeder = list.get(near.get(i));
            boolean same = feeder.build == current;
            if(!plant(unit, fire, feeder.build, reach, same && approaching)) continue;
            boolean walk = !spot.epsilonEquals(unit.x, unit.y, 0.01f);
            if(!CutRules.mayGo(walk, gathering, SquadRules.dangerous(risk, toughness), underFire, rallies)) continue;
            float score = CutRules.score(unit.dst(spot.x, spot.y), 0f, feeder.depth) + penalty - (same ? keepBonus : 0f);
            if(score >= bestScore) continue;
            best = feeder;
            bestScore = score;
            bestX = spot.x;
            bestY = spot.y;
            stay = !walk;
        }
        if(best == null){
            drop();
            return;
        }
        if(best.build != current){
            bestHealth = best.build.health;
            futile = 0f;
        }
        chosen = best;
        standX = bestX;
        standY = bestY;
        approaching = !stay;
    }

    /** Отбирает в {@link #near} самые многообещающие участки поблизости. */
    private void shortlist(Unit unit, Seq<Feeders.Feeder> list, float reach, @Nullable Building current){
        near.clear();
        bounds.clear();
        for(int i = 0; i < list.size; i++){
            Feeders.Feeder feeder = list.get(i);
            float distance = unit.dst(feeder.build);
            if(distance > reach + CutRules.approach) continue;
            float bound = CutRules.score(Math.max(0f, distance - reach), 0f, feeder.depth)
                - (feeder.build == current ? keepBonus : 0f);
            if(near.size >= CutRules.candidates && bound >= bounds.get(near.size - 1)) continue;
            if(!valid(unit, feeder) || banned.get(feeder.build.pos(), 0f) > Time.time
                //под куполом снаряд погаснет на нём же
                || domes.covered(feeder.build.x, feeder.build.y)) continue;
            int at = near.size;
            while(at > 0 && bounds.get(at - 1) > bound) at--;
            near.insert(at, i);
            bounds.insert(at, bound);
            if(near.size > CutRules.candidates){
                near.pop();
                bounds.pop();
            }
        }
    }

    /**
     * Ищет, откуда бить этот участок: либо с места, либо с точки в стороне, куда есть прямая дорога и
     * где меньше огня. Точка - в spot, огонь - в {@link #risk} и {@link #penalty}.
     *
     * @param settling уже идёт на позицию: пусть дойдёт до неё, а не встанет на краю дальности
     */
    private boolean plant(Unit unit, FireDiscs fire, Building target, float reach, boolean settling){
        float stand = reach * CutRules.standShare;
        float here = fire.at(unit.x, unit.y);
        float best = Float.MAX_VALUE;
        if(unit.within(target, reach) && (!settling || unit.within(target, stand + arriveRadius))){
            spot.set(unit.x, unit.y);
            risk = here;
            penalty = best = here * CutRules.dangerCost;
            if(here <= 0f) return true;
        }
        float chosenX = spot.x, chosenY = spot.y;
        float base = Angles.angle(target.x, target.y, unit.x, unit.y);
        for(float angle : angles){
            trial.trns(base + angle, stand).add(target.x, target.y);
            float walk = unit.dst(trial.x, trial.y);
            if(walk >= best) continue;
            if(!DirectPath.passable(brain.mines, unit, World.toTile(trial.x), World.toTile(trial.y))
                || !DirectPath.clear(brain.mines, unit, trial.x, trial.y)) continue;
            float there = fire.at(trial.x, trial.y), way = wayFire(fire, unit.x, unit.y, trial.x, trial.y);
            //огонь по дороге сверх того, что есть на её концах, тоже чего-то стоит
            float cost = (there + Math.max(0f, way - Math.max(here, there))) * CutRules.dangerCost;
            if(walk + cost >= best) continue;
            best = walk + cost;
            chosenX = trial.x;
            chosenY = trial.y;
            risk = Math.max(way, there);
            penalty = cost;
        }
        if(best == Float.MAX_VALUE) return false;
        spot.set(chosenX, chosenY);
        return true;
    }

    private static float wayFire(FireDiscs fire, float fromX, float fromY, float x, float y){
        int steps = Mathf.ceil(Mathf.dst(fromX, fromY, x, y) / sampleStep);
        float worst = 0f;
        for(int i = 1; i < steps; i++){
            float share = i / (float)steps;
            worst = Math.max(worst, fire.at(fromX + (x - fromX) * share, fromY + (y - fromY) * share));
        }
        return worst;
    }
}
