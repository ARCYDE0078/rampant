package rampant.ai;

import arc.math.*;
import arc.util.*;
import mindustry.ai.types.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Обычный наземный ИИ игры, но дорогу к ядру выбирает в обход турелей, копится с отрядом перед
 * огнём и отступает вместе с ним. Саппорт держится за спиной у крепкого союзника, а дальнобойный
 * расстреливает турели, оставаясь вне их досягаемости. Умеющий взлетать перелетает оборону.
 */
public class RampantGroundAI extends GroundAI implements SquadMember, Rider{
    private final Brain brain;
    private final GroundSteering steering;
    private final SupportSteering support;
    private final KiteSteering kite;
    private final FlightSteering flight;
    private final Member member = new Member(this);
    private final Ride ride = new Ride();
    private final Volleys.Seat seat = new Volleys.Seat();
    /** Стоял ли на последнем ходу, дожидаясь транспорта. */
    private boolean awaiting;
    private final StuckWatch watch = new StuckWatch();
    private final float[] probe = new float[2];
    /** kiting живёт до следующего хода: по нему же наводится оружие в начале следующего тика. */
    private boolean following, fleeing, kiting;
    /** Цель налёта, которую расстреливаем, стоя на месте; как и kiting, живёт до следующего хода. */
    private @Nullable Building prey;
    /** Вёл ли на последнем ходу полёт: перелёт или посадка. */
    private boolean flightRouting;
    /** Идёт ли юнит сейчас по нашей воле - только это проверяет антизастревание. */
    private boolean going;

    /** Какую долю конуса стрельбы считать наведением: с запасом, чтобы разрешённый выстрелил тут же. */
    private static final float aimShare = 0.8f;

    public RampantGroundAI(Brain brain){
        this.brain = brain;
        steering = new GroundSteering(brain);
        support = new SupportSteering(steering);
        kite = new KiteSteering(brain);
        flight = new FlightSteering(brain, steering);
    }

    @Override
    public void updateMovement(){
        steering.clear();
        flight.clear();
        following = fleeing = kiting = flightRouting = going = awaiting = false;
        Building previous = prey;
        prey = null;
        act(previous);
        //занят другим - выбранная турель забыта, и оружие снова наводится как обычно
        if(!kiting) kite.drop();
        if(steering.routing && !steering.holding) going = true;
        watch.update(Time.delta, unit.x, unit.y, going);
    }

    private void act(@Nullable Building previous){
        //налётчику не до других затей: перелёт увёл бы его к ядру, а отстрел турелей - в сторону
        boolean raiding = brain.squads.raids.raiding(this, unit);
        //застрявшего на время ведёт одна игра, без наших хитростей
        if(!watch.fallingBack()){
            Refuge refuge = brain.squads.retreatOf(this, unit);
            if(refuge != null){
                boolean away = !refuge.arrived(unit.x, unit.y);
                if(RetreatSteering.step(brain, this, this, unit, refuge)){
                    //не идём - добежали или дороги отсюда нет (мы над глубиной): тогда с негодного места уходим сами
                    flight.settle(this, unit, !away || !refuge.next(unit.x, unit.y, probe));
                    fleeing = true;
                    going = away;
                    return;
                }
            }
            //транспорт уже рядом - стоим, чтобы ему не гоняться за нами
            if(ride.awaited(brain, unit)){
                awaiting = true;
                flight.settle(this, unit, true);
                faceTarget();
                return;
            }
            //опекающий уже примерялся к турелям - рядом с опекаемым
            boolean leashed = false;
            if(brain.uses(Tactic.support)){
                Unit anchor = member.anchor();
                if(anchor != null){
                    //дальнобойный саппорт бьёт турели, пока для этого не надо отрываться от опекаемого
                    leashed = true;
                    if(!raiding && snipe(anchor)) return;
                    if(brain.uses(Tactic.novaFlight) && FlightSteering.able(unit)){
                        if(flight.escorts(unit, anchor)){
                            steering.clear();
                            flight.escort(this, unit, anchor);
                            following = true;
                            return;
                        }
                        //отстали за стеной: сперва решаем, не перелететь ли, а дальше полетим уже к нему
                        if(!raiding && flight.separated(unit, anchor) && flight.step(this, unit)){
                            steering.clear();
                            flightRouting = true;
                            going = true;
                            return;
                        }
                    }
                    if(support.follow(this, unit, anchor)){
                        flight.settle(this, unit, !support.walking);
                        following = true;
                        going = support.walking;
                        return;
                    }
                }
            }
            if(raiding && raid(previous)) return;
            if(!raiding && !leashed && snipe(null)) return;
            if(!raiding && brain.uses(Tactic.novaFlight) && FlightSteering.able(unit)
                && !brain.squads.charging(this, unit) && flight.step(this, unit)){
                steering.clear();
                flightRouting = true;
                going = true;
                return;
            }
        }
        if(flight.glide(this, unit)){
            flightRouting = true;
            faceTarget();
            return;
        }
        super.updateMovement();
    }

    /**
     * Расстрел турели с безопасного расстояния.
     *
     * @param ward опекаемый, от которого нельзя отрываться, или null
     * @return false - обстреливать некого
     */
    private boolean snipe(@Nullable Unit ward){
        if(!brain.uses(Tactic.kiting) || brain.squads.charging(this, unit) || !kite.step(this, unit, ward)) return false;
        kiting = true;
        going = kite.walking;
        Building turret = kite.aim(unit);
        if(turret != null) aimAt(turret);
        flight.settle(this, unit, !kite.walking);
        return true;
    }

    @Override
    public void updateWeapons(){
        super.updateWeapons();
        //игра наводит оружие раньше, чем делает ход: kiting и турель здесь - с прошлого тика
        if(kiting){
            ForceProjector.ForceBuild dome = kite.dome(unit);
            if(dome != null) shootDome(dome);
            else shootBursts();
        }
        volley();
    }

    /** Проектор в середине купола дальше своей дальности, и игра огня не откроет - а снаряду хватит и купола. */
    private void shootDome(ForceProjector.ForceBuild dome){
        if(!shouldFire() || !shouldShoot()) return;
        float rotation = unit.rotation - 90f;
        float edge = dome.realRadius() * ShieldRules.inradius;
        for(WeaponMount mount : unit.mounts){
            Weapon weapon = mount.weapon;
            //уже стреляющее (хоть по юниту поближе) не трогаем
            if(mount.shoot || !KiteSteering.hitsGround(weapon) || KiteSteering.pierces(weapon)) continue;
            float x = unit.x + Angles.trnsx(rotation, weapon.x, weapon.y),
                y = unit.y + Angles.trnsy(rotation, weapon.x, weapon.y);
            if(!dome.within(x, y, KiteSteering.flight(weapon) + edge)) continue;
            force(mount, dome);
        }
    }

    /** Дальше самих снарядов, где достают одни осколки, игра стрелять не станет - открываем огонь сами. */
    private void shootBursts(){
        Building turret = kite.aim(unit);
        if(turret == null || !shouldFire() || !shouldShoot()) return;
        float rotation = unit.rotation - 90f;
        for(WeaponMount mount : unit.mounts){
            Weapon weapon = mount.weapon;
            //уже стреляющее (хоть по юниту поближе) не трогаем
            if(mount.shoot || !KiteSteering.hitsGround(weapon)) continue;
            float burst = KiteSteering.burst(weapon);
            if(burst <= 0f) continue;
            float x = unit.x + Angles.trnsx(rotation, weapon.x, weapon.y),
                y = unit.y + Angles.trnsy(rotation, weapon.x, weapon.y);
            if(!turret.within(x, y, weapon.range() + burst + turret.block.size * tilesize / 2f)) continue;
            force(mount, turret);
        }
    }

    private void force(WeaponMount mount, Building build){
        mount.target = build;
        mount.shoot = mount.rotate = true;
        mount.aimX = unit.aimX = build.x;
        mount.aimY = unit.aimY = build.y;
        unit.isShooting = true;
    }

    /** Залповое орудие не стреляет, пока не готовы стоящие рядом. */
    private void volley(){
        //обезоруженный и так не выстрелит - ждать его незачем
        if(!brain.uses(Tactic.volley) || !unit.canShoot()) return;
        boolean wants = false, ready = true;
        float patience = 0f;
        for(WeaponMount mount : unit.mounts){
            Weapon weapon = mount.weapon;
            if(!mount.shoot || !charged(weapon)) continue;
            wants = true;
            //наведение считается так же, как это делает само оружие перед выстрелом
            ready &= mount.reload <= 0.0001f && Angles.within(
                weapon.rotate ? mount.rotation : unit.rotation + weapon.baseRotation,
                weapon.rotate ? mount.targetRotation : unit.angleTo(mount.aimX, mount.aimY),
                weapon.shootCone * aimShare);
            patience = Math.max(patience,
                VolleyRules.patience(weapon.reload / Math.max(unit.reloadMultiplier, 0.1f)));
        }
        if(!wants || brain.volleys.ask(seat, unit, ready, patience)) return;

        unit.isShooting = false;
        for(WeaponMount mount : unit.mounts){
            if(charged(mount.weapon)) mount.shoot = false;
            unit.isShooting |= mount.shoot;
        }
    }

    private static boolean charged(Weapon weapon){
        return VolleyRules.charged(weapon.shoot.firstShotDelay, weapon.reload);
    }

    /** Цель налёта уже на мушке - стоим и громим её. @return false - до целей ещё идти */
    private boolean raid(@Nullable Building previous){
        float reach = KiteSteering.reach(unit) * RaidRules.aimShare;
        if(reach <= 0f || brain.squads.charging(this, unit)) return false;
        prey = brain.squads.raids.target(this, unit, reach, previous);
        if(prey == null) return false;
        aimAt(prey);
        unit.lookAt(prey);
        //стоящий и стреляющий считается пришедшим - отряд не ждёт его впустую
        brain.squads.hold(this, unit, true, false);
        flight.settle(this, unit, true);
        return true;
    }

    /** Наводит на постройку всё, что уже достаёт, не дожидаясь, пока игра сама перевыберет цель. */
    private void aimAt(Building build){
        target = build;
        for(WeaponMount mount : unit.mounts){
            if(!KiteSteering.hitsGround(mount.weapon)) continue;
            if(unit.within(build, mount.weapon.range() + build.block.size * tilesize / 2f)) mount.target = build;
        }
    }

    @Override
    public Teamc findTarget(float x, float y, float range, boolean air, boolean ground){
        Building chosen = !ground ? null : kiting ? kite.aim(unit) : prey != null && prey.isValid() ? prey : null;
        if(chosen != null && Mathf.within(x, y, chosen.x, chosen.y, range + chosen.block.size * tilesize / 2f)){
            return chosen;
        }
        return super.findTarget(x, y, range, air, ground);
    }

    @Override
    public void pathfind(int pathTarget, boolean stopAtTargetTile, boolean avoidance){
        if(watch.fallingBack() || brain.squads.charging(this, unit)
            || !steering.step(this, unit, pathTarget, stopAtTargetTile, avoidance)){
            super.pathfind(pathTarget, stopAtTargetTile, avoidance);
        }
    }

    @Override
    public Member member(){
        return member;
    }

    @Override
    public boolean enlistable(){
        return true;
    }

    @Override
    public Ride ride(){
        return ride;
    }

    @Override
    public boolean boardable(){
        //налётчика унесли бы к ядру
        return !fleeing && !following && !kiting && !flightRouting && !flight.up()
            && !brain.squads.raids.raiding(this, unit);
    }

    @Override
    public boolean canRaid(){
        return !watch.fallingBack() && KiteSteering.reach(unit) > 0f;
    }

    /** Цель налёта, по которой сейчас стреляем с места, или null. */
    public @Nullable Building raidTarget(){
        return prey;
    }

    /** Ждал ли на последнем ходу транспорт. */
    public boolean awaiting(){
        return awaiting;
    }

    @Override
    public boolean canRetreat(){
        //застрявший отхода не слушает, и отряду незачем ждать его в убежище
        return !watch.fallingBack();
    }

    @Override
    public Routes.Slot routeSlot(){
        //летящему прокладывать нужно воздушную дорогу с его места
        return flight.up() && flight.slot != null ? flight.slot : steering.slot;
    }

    /** Шёл ли юнит по нашему маршруту на последнем ходу. */
    public boolean routing(){
        return steering.routing;
    }

    /** Ждал ли своих на последнем шаге по дороге. */
    public boolean holding(){
        return steering.holding;
    }

    /** Стоял ли на последнем шаге у края тяжёлой турели, дожидаясь, пока залп примут приманки. */
    public boolean baiting(){
        return steering.baiting;
    }

    /** Притормозил ли на последнем шаге, пропуская вперёд передний ряд. */
    public boolean trailing(){
        return steering.trailing;
    }

    /** Бежал ли напрямик в пролом. */
    public boolean rushing(){
        return steering.rushing;
    }

    /** Вёл ли на последнем ходу себя как саппорт при опекаемом. */
    public boolean following(){
        return following;
    }

    /** Перелетал или садился ли на последнем ходу по нашей воле. */
    public boolean flying(){
        return flightRouting;
    }

    /** Хочет ли сейчас быть в воздухе. */
    public boolean wantsAir(){
        return flight.up();
    }

    /** Обстреливал ли на последнем ходу турель с безопасного расстояния. */
    public boolean kiting(){
        return kiting;
    }

    /** Эта турель (или щитовой проектор), или null. */
    public @Nullable Building kiteTarget(){
        return kiting ? kite.aim(unit) : null;
    }

    /** Бил ли на последнем ходу по стоящему куполу. */
    public boolean breaching(){
        return kiting && kite.dome(unit) != null;
    }

    /** Отступал ли на последнем ходу. */
    public boolean fleeing(){
        return fleeing;
    }

    /** Отдан ли сейчас обычному ИИ из-за того, что застрял. */
    public boolean fallingBack(){
        return watch.fallingBack();
    }
}
