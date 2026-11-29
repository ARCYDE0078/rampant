package rampant.ai;

import arc.math.*;
import arc.math.geom.*;
import arc.util.*;
import mindustry.ai.types.*;
import mindustry.entities.*;
import mindustry.gen.*;
import mindustry.world.meta.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;
import static mindustry.world.meta.BlockFlag.*;

/**
 * Летающий ИИ игры, который выбирает, какую из подходящих целей меньше прикрывают, и летит к ней
 * в обход зенитных турелей. Перед огнём ждёт свой отряд, вблизи цели атакует как обычно. Умеющий
 * носить сперва перевозит наземных. Когда бьют по своей базе неподалёку, может отвлечься на защиту,
 * а приставленный к осаждающему держится возле него и отгоняет противника.
 */
public class RampantFlyingAI extends FlyingAI implements SquadMember, Carrier{
    /** Тот же набор, из которого игра выбирает цель при «случайных целях волн». */
    private static final BlockFlag[] randomFlags = {core, storage, generator, launchPad, factory, repair, battery, reactor, drill};
    private static final Rand random = new Rand();
    private static final Vec2 move = new Vec2(), rally = new Vec2(), side = new Vec2();
    /** Куда пробовать свернуть, огибая зенитки в погоне, и на сколько вперёд смотреть. */
    private static final float[] turns = {0f, 45f, -45f, 90f, -90f};
    private static final float skirtAhead = 48f;
    /** В таком круге у точки сбора летающие зависают. */
    private static final float loiterRadius = 40f;
    /** Не умеющие зависать ходят по этому кругу: на сколько градусов целиться вперёд и каким ходом. */
    private static final float circleStep = 60f, circlePace = 0.5f;
    /** Как часто заново решать, какой род целей интересен. */
    private static final float planTicks = 30f;
    /** На сколько крупных клеток вперёд смотреть: так ломаная по сетке сглаживается. */
    private static final int lookAhead = 3;
    private static final float engageSlack = 1.5f;

    private final Brain brain;
    private final Member member = new Member(this);
    private final TransportSteering transport;
    private Routes.Slot slot;
    /** Последнее готовое поле: выручает, пока для нового ещё идёт расчёт. */
    private @Nullable Routes.Slot ready;
    /** Род целей, к которым ведём; null - сейчас действует обычный ИИ. */
    private @Nullable BlockFlag plan;
    private float planTimer;
    private @Nullable Building goal;
    /** Долетели и атакуем: цель не меняем, пока она жива и рядом. */
    private boolean engaged, routing, holding, fleeing;
    /** Летел ли на последнем ходу защищать свою базу. */
    private boolean defending;
    /** Идёт ли в налёт: живёт до следующего хода, по нему же в начале тика наводится оружие. */
    private boolean raiding;
    /** Кого прикрывал на последнем ходу и от кого отбивался, или null. */
    private @Nullable Unit ward, foe;

    public RampantFlyingAI(Brain brain){
        this.brain = brain;
        transport = new TransportSteering(brain);
    }

    @Override
    public TransportSteering transport(){
        return transport;
    }

    @Override
    public boolean enlistable(){
        return !transport.busy() && !member.escorting();
    }

    @Override
    public boolean canEscort(){
        return !transport.busy() && unit.isFlying() && unit.hasWeapons() && brain.uses(Tactic.airAvoid);
    }

    /** Кого прикрывал на последнем ходу, или null. */
    public @Nullable Unit ward(){
        return ward;
    }

    @Override
    public Member member(){
        return member;
    }

    @Override
    public boolean canRetreat(){
        return true;
    }

    @Override
    public boolean canRaid(){
        return !transport.busy() && !member.escorting() && unit.type.targetGround && KiteSteering.reach(unit) > 0f;
    }

    @Override
    public boolean canGuard(){
        return !transport.busy() && !member.escorting();
    }

    /** Летел ли на последнем ходу защищать свою базу. */
    public boolean defending(){
        return defending;
    }

    @Override
    public boolean canHunt(){
        //умеющему носить наземных есть дело поважнее
        return !transport.busy() && !member.escorting() && unit.isFlying() && unit.hasWeapons()
            && unit.type.speed >= HuntRules.minSpeed
            && !(unit instanceof Payloadc && unit.type.pickupUnits && unit.type.payloadCapacity > 0f);
    }

    @Override
    public Routes.Slot routeSlot(){
        return transport.slot != null ? transport.slot : slot;
    }

    /** Отступал ли на последнем ходу. */
    public boolean fleeing(){
        return fleeing;
    }

    /** Ждал ли своих на последнем ходу. */
    public boolean holding(){
        return holding;
    }

    /** Летел ли юнит по нашему маршруту на последнем ходу. */
    public boolean routing(){
        return routing;
    }

    public boolean engaged(){
        return engaged;
    }

    public @Nullable Building goal(){
        return goal;
    }

    @Override
    public void updateMovement(){
        slot = null;
        routing = holding = fleeing = defending = false;
        ward = foe = null;
        raiding = brain.squads.raids.raiding(this, unit);
        Perimeter.Escort escort = brain.squads.perimeter.escort(this, unit);

        //за новую перевозку не берётся тот, чей отряд отступает, идёт до конца или в налёте;
        //а начатая важнее: раненый носитель сперва высаживает груз и только потом бежит
        Refuge refuge = brain.squads.retreatOf(this, unit);
        if(transport.step(this, unit, refuge == null && !raiding && escort == null
            && !brain.squads.charging(this, unit))){
            if(transport.busy()) brain.squads.leave(member);
            forget();
            return;
        }

        Unit prey = brain.squads.hunts.prey(this, unit);
        if(prey != null){
            forget();
            planTimer = 0f;
            chase(prey);
            return;
        }

        if(refuge != null && RetreatSteering.step(brain, this, this, unit, refuge)){
            forget();
            fleeing = true;
            return;
        }

        Guards.Alarm alarm = brain.squads.guards.order(this, unit);
        if(alarm != null){
            forget();
            planTimer = 0f;
            defending = true;
            defend(alarm);
            return;
        }

        if(escort != null){
            forget();
            planTimer = 0f;
            protect(escort);
            return;
        }

        //идущему до конца обходы не нужны - только обычная атака игры
        if(brain.squads.charging(this, unit)
            || !brain.uses(Tactic.airAvoid) || !unit.hasWeapons() || !unit.isFlying()){
            forget();
            planTimer = 0f;
            super.updateMovement();
            return;
        }

        if(raiding){
            //после налёта род целей выбираем сразу, а не по старому таймеру
            plan = null;
            planTimer = 0f;
            if(!followRaid()){
                forget();
                super.updateMovement();
            }
            return;
        }

        planTimer -= Time.delta;
        if(planTimer <= 0f){
            planTimer = planTicks;
            plan = choosePlan();
        }

        if(plan == null){
            forget();
            super.updateMovement();
            return;
        }

        if(engaged){
            if(valid(goal) && unit.within(goal, engageRadius(goal) * engageSlack)){
                target = goal;
                super.updateMovement();
                return;
            }
            //цель разрушена или нас унесло далеко - выбираем заново
            forget();
        }

        if(!followRoute()){
            forget();
            super.updateMovement();
        }
    }

    /** Погоня за юнитом игрока: достаём - атакуем как обычно, нет - летим на упреждение мимо зениток. */
    private void chase(Unit prey){
        target = prey;
        if(unit.within(prey, unit.range() + prey.hitSize / 2f)){
            super.updateMovement();
            return;
        }
        unloadPayloads();
        brain.squads.hunts.aim(this, unit, move).sub(unit).setLength(prefSpeed());
        dash();
    }

    /** Эскорт: на своём месте возле осаждающего, а подлетевшего противника атакует как обычно. */
    private void protect(Perimeter.Escort escort){
        ward = escort.ward;
        foe = brain.squads.perimeter.threat(unit, ward);
        if(foe != null){
            target = foe;
            if(unit.within(foe, unit.range() + foe.hitSize / 2f)){
                super.updateMovement();
                return;
            }
            unloadPayloads();
            SiegeSteering.fly(brain, this, unit, foe.x, foe.y);
            unit.lookAt(foe);
            return;
        }

        unloadPayloads();
        brain.squads.perimeter.station(escort, unit, rally);
        if(!unit.type.omniMovement && unit.within(rally, loiterRadius * 2f)){
            circle(rally);
            return;
        }
        SiegeSteering.fly(brain, this, unit, rally.x, rally.y);
        if(target != null && unit.within(target, unit.range())) unit.lookAt(target);
        else if(unit.moving()) unit.lookAt(unit.vel().angle());
    }

    /** Летит по направлению move, сворачивая от зениток и не слипаясь с соседями. */
    private void dash(){
        skirt(move);
        unit.lookAt(move.angle());
        SpreadSteering.apply(brain, unit, move);
        unit.movePref(move);
    }

    /** Защита базы: обидчика атакуем как обычно, а без него держимся у разбитого. */
    private void defend(Guards.Alarm alarm){
        Teamc foe = alarm.foe();
        if(foe != null && !Guards.hits(unit.type, foe)) foe = null;
        if(foe != null){
            target = foe;
            float size = foe instanceof Sized sized ? sized.hitSize() : 0f;
            if(unit.within(foe, unit.range() + size / 2f)){
                super.updateMovement();
                return;
            }
            move.set(foe.getX(), foe.getY());
        }else{
            move.set(alarm.x(), alarm.y());
            if(unit.within(move.x, move.y, GuardRules.standRadius * 2f)){
                //обычный ИИ без цели увёл бы к чужому ядру - зависаем сами
                if(unit.type.omniMovement) moveTo(rally.set(move), GuardRules.standRadius);
                else circle(rally.set(move));
                faceTarget();
                return;
            }
        }
        unloadPayloads();
        move.sub(unit).setLength(prefSpeed());
        dash();
    }

    /** Впереди зенитки - берём в сторону, насколько нужно, но не назад. */
    private void skirt(Vec2 way){
        for(float turn : turns){
            side.set(way).rotate(turn).setLength(skirtAhead).add(unit);
            if(brain.squads.hunts.covered(unit.team, side.x, side.y)) continue;
            way.rotate(turn);
            return;
        }
    }

    private boolean followRoute(){
        int toughness = brain.squads.toughnessFor(this, unit);
        slot = brain.routes.air(unit.team, plan, toughness);
        RouteField field = slot.field();
        if(field != null){
            ready = slot;
        }else if(ready != null && ready.team == unit.team && ready.goal == plan){
            field = ready.field();
        }
        if(field == null) return false;

        int width = field.width;
        int node = IntelGrid.cellOf(unit.x, width) + IntelGrid.cellOf(unit.y, field.height) * width;
        int source = field.owner[node];
        if(source < 0) return false;
        Building build = world.build(field.goals[source]);
        if(!valid(build)) return false;

        goal = build;
        target = build;

        if(waitForSquad(field, node, toughness)) return true;

        if(unit.within(build, engageRadius(build))){
            engaged = true;
            super.updateMovement();
            return true;
        }

        fly(field, node, build);
        return true;
    }

    /**
     * Налёт: свою цель в пределах атаки бьём как обычно, а до тех пор летим к целям в обход зениток.
     *
     * @return false - дороги пока нет, пусть ведёт игра
     */
    private boolean followRaid(){
        float reach = engageReach();
        Building prey = brain.squads.raids.target(this, unit, engaged ? reach * engageSlack : reach, goal);
        if(prey != null){
            goal = prey;
            target = prey;
            engaged = true;
            super.updateMovement();
            return true;
        }
        forget();

        int toughness = brain.squads.toughnessFor(this, unit);
        slot = brain.squads.raids.slot(this, unit, 0, toughness);
        if(slot == null) return false;
        RouteField field = slot.field();
        if(field != null){
            ready = slot;
        }else if(ready != null && slot.sameRaid(ready)){
            field = ready.field();
        }
        if(field == null) return false;

        int width = field.width;
        int node = IntelGrid.cellOf(unit.x, width) + IntelGrid.cellOf(unit.y, field.height) * width;
        int source = field.owner[node];
        if(source < 0) return false;
        //постройки у конца дороги может уже не быть, но само место - всё ещё там, где остальные цели
        Building build = world.build(field.goals[source]);
        if(valid(build)){
            goal = build;
            target = build;
        }

        if(waitForSquad(field, node, toughness)) return true;
        fly(field, node, build);
        return true;
    }

    /** Летит на несколько клеток вперёд по дороге, а в самом её конце - прямо к постройке. */
    private void fly(RouteField field, int node, @Nullable Building end){
        int width = field.width;
        boolean arrived = false;
        for(int i = 0; i < lookAhead; i++){
            int next = field.next(node % width, node / width);
            if(next < 0 || next == node){
                arrived = true;
                break;
            }
            node = next;
        }

        unloadPayloads();
        boolean direct = arrived && end != null;
        float x = direct ? end.x : IntelGrid.center(node % width);
        float y = direct ? end.y : IntelGrid.center(node / width);
        move.set(x - unit.x, y - unit.y).setLength(prefSpeed());
        //смотрим туда, куда ведёт дорога: отворот от соседей не должен крутить корпус
        unit.lookAt(move.angle());
        SpreadSteering.apply(brain, unit, move);
        unit.movePref(move);
        routing = true;
    }

    /** Огонь впереди, а отряд ещё не собрался - зависаем у точки сбора. */
    private boolean waitForSquad(RouteField field, int node, int toughness){
        if(!brain.uses(Tactic.rally)) return false;
        boolean safeHere = !brain.squads.dangerousAt(unit.team, true, toughness, unit.x, unit.y);

        boolean front = false;
        int width = field.width;
        for(int i = 0; i < SquadRules.airLookAhead && !front; i++){
            int next = field.next(node % width, node / width);
            if(next < 0 || next == node) break;
            node = next;
            front = brain.squads.firingAt(unit.team, true, toughness,
                IntelGrid.center(node % width), IntelGrid.center(node / width));
        }
        if(!brain.squads.hold(this, unit, safeHere, front)) return false;

        Squad squad = member.squad();
        rally.set(squad.rallyX(), squad.rallyY());
        if(unit.type.omniMovement){
            moveTo(rally, loiterRadius);
            if(goal != null) unit.lookAt(unit.angleTo(goal));
        }else{
            circle(rally);
        }
        routing = holding = true;
        return true;
    }

    /**
     * Кружит над точкой, глядя по ходу. Так ждут звенья, летящие только носом вперёд: висеть на месте
     * они не умеют, а развёрнутые лицом к цели сами уползали бы под огонь.
     */
    private void circle(Vec2 centre){
        //далеко от круга возвращаемся на полном ходу
        boolean outside = !unit.within(centre, loiterRadius * 1.5f);
        move.trns(centre.angleTo(unit) + circleStep, loiterRadius).add(centre).sub(unit)
            .setLength(prefSpeed() * (outside ? 1f : circlePace));
        unit.lookAt(move.angle());
        unit.movePref(move);
    }

    /** Повторяет выбор цели игрой (FlyingAI.findMainTarget), но возвращает род целей, а не ближайшую из них. */
    private @Nullable BlockFlag choosePlan(){
        Teamc nearestCore = targetFlag(unit.x, unit.y, core, true);
        //ядро под боком - тут решает обычный ИИ
        if(nearestCore != null && unit.within(nearestCore, unit.range())) return null;

        if(state.rules.randomWaveAI){
            random.setSeed(unit.type.id + (state.rules.waves ? state.wave : unit.id));
            for(int attempt = 0; attempt < 5; attempt++){
                BlockFlag flag = randomFlags[random.random(randomFlags.length - 1)];
                if(targetFlagActive(unit.x, unit.y, flag, true) != null) return flag;
            }
            if(closestInRange() != null) return null;
        }else{
            for(BlockFlag flag : unit.type.targetFlags){
                if(flag == null){
                    //по списку этого юнита «ближайший противник» важнее остальных целей
                    if(closestInRange() != null) return null;
                }else if(unit.type.targetGround && targetFlagActive(unit.x, unit.y, flag, true) != null){
                    return flag;
                }
            }
        }

        return nearestCore != null ? core : null;
    }

    private Teamc closestInRange(){
        return target(unit.x, unit.y, unit.range(), unit.type.targetAir, unit.type.targetGround);
    }

    private float engageRadius(Building build){
        return engageReach() + build.block.size * tilesize / 2f;
    }

    /** С какого расстояния до края постройки начинается обычная атака игры. */
    private float engageReach(){
        return Math.max(Math.max(unit.type.range * 1.2f, unit.type.circleTargetRadius * 2f + 40f), 80f);
    }

    private boolean valid(Building build){
        return build != null && build.isValid() && build.team != unit.team;
    }

    private void forget(){
        goal = null;
        engaged = false;
    }

    @Override
    public Teamc findMainTarget(float x, float y, float range, boolean air, boolean ground){
        Unit prey = brain.squads.hunts.prey(this, unit);
        if(prey != null) return prey;
        //эскорт не высматривает дальние цели: бьёт то, что достаёт со своего места
        //именно target: findTarget игры сам спрашивает findMainTarget, и вышел бы бесконечный круг
        if(ward != null){
            return foe != null && foe.isAdded() && !foe.dead && foe.within(x, y, range + foe.hitSize / 2f)
                ? foe : target(x, y, range, air, ground);
        }
        if(!valid(goal)) return super.findMainTarget(x, y, range, air, ground);

        Teamc nearestCore = targetFlag(x, y, core, true);
        if(nearestCore != null && Mathf.within(x, y, nearestCore.getX(), nearestCore.getY(), range)) return nearestCore;
        return goal;
    }

    @Override
    public Teamc findTarget(float x, float y, float range, boolean air, boolean ground){
        Unit prey = brain.squads.hunts.prey(this, unit);
        if(prey != null && (prey.isFlying() ? air : ground) && prey.within(x, y, range + prey.hitSize / 2f)) return prey;
        if(foe != null && foe.isAdded() && !foe.dead && (foe.isFlying() ? air : ground)
            && foe.within(x, y, range + foe.hitSize / 2f)) return foe;
        //налётчик не отвлекается на то, что подвернулось ближе его цели
        if(raiding && engaged && ground && valid(goal)
            && Mathf.within(x, y, goal.x, goal.y, range + goal.block.size * tilesize / 2f)) return goal;
        return super.findTarget(x, y, range, air, ground);
    }
}
