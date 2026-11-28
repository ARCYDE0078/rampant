package rampant.ai;

import arc.math.*;
import arc.math.geom.*;
import arc.util.*;
import mindustry.ai.*;
import mindustry.ai.types.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.*;
import mindustry.world.meta.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Обычный наземный ИИ игры, но дорогу к ядру выбирает в обход турелей, копится с отрядом перед
 * огнём и отступает вместе с ним. Саппорт держится за спиной у крепкого союзника, а дальнобойный
 * расстреливает турели, оставаясь вне их досягаемости. Умеющий взлетать перелетает оборону и
 * подскакивает от огня, не достающего летящих. Когда бьют по своей базе неподалёку, ближние отряды
 * ненадолго идут отбиваться.
 */
public class RampantGroundAI extends GroundAI implements SquadMember, Rider{
    private final Brain brain;
    private final GroundSteering steering;
    private final SupportSteering support;
    private final KiteSteering kite;
    private final FlightSteering flight;
    private final HopSteering hop = new HopSteering();
    private final RotationSteering mend = new RotationSteering();
    private final GuardSteering defence = new GuardSteering();
    /** Шёл ли на последнем ходу защищать свою базу. */
    private boolean defending;
    private final Member member = new Member(this);
    private final Ride ride = new Ride();
    private final Volleys.Seat seat = new Volleys.Seat();
    /** Стоял ли на последнем ходу, дожидаясь транспорта. */
    private boolean awaiting;
    private final StuckWatch watch = new StuckWatch();
    private final Dodge dodge = new Dodge();
    /** Уходил ли на последнем ходу из-под снаряда. */
    private boolean dodging;
    private final float[] probe = new float[2];
    /** kiting живёт до следующего хода: по нему же наводится оружие в начале следующего тика. */
    private boolean following, fleeing, kiting;
    /** Отходил ли на последнем ходу раненым к лекарю и дожидался ли сам, как лекарь, раненого. */
    private boolean mending, attending;
    /** Цель налёта, которую расстреливаем, стоя на месте; как и kiting, живёт до следующего хода. */
    private @Nullable Building prey;
    /** Общий пролом: что решено и когда решать снова. */
    private final Breaches.Choice breach = new Breaches.Choice();
    private float breachTimer;
    /** Ломаем ли на этом ходу постройку сообща; видно ли её и надо ли подбираться к ней вдоль стены. */
    private boolean assaulting, wallClear, sliding;
    /** Сколько тиков подряд не выходит выстрелить по общей цели. */
    private float noShot;

    private static final float breachTicks = 20f;
    /** Столько терпит, не стреляя по другим стенам, пока подбирается к общей цели. */
    private static final float patienceTicks = 240f;
    /** С какого расстояния перед общей целью удобно по ней бить, не задевая соседние. */
    private static final float standOff = 40f;
    /** Вёл ли на последнем ходу полёт: перелёт или посадка. */
    private boolean flightRouting;
    /** Идёт ли юнит сейчас по нашей воле - только это проверяет антизастревание. */
    private boolean going;

    /** Какую долю конуса стрельбы считать наведением: с запасом, чтобы разрешённый выстрелил тут же. */
    private static final float aimShare = 0.8f;
    private static final Vec2 slide = new Vec2();

    Mines mines(){
        return brain.mines;
    }

    public RampantGroundAI(Brain brain){
        this.brain = brain;
        steering = new GroundSteering(brain);
        support = new SupportSteering(steering);
        kite = new KiteSteering(brain);
        flight = new FlightSteering(brain, steering);
    }

    @Override
    public void updateMovement(){
        float height = unit.elevation;
        hop.step(brain, unit);
        flight.hopping = hop.active;
        drive();
        //высота в подскоке - после всего остального: обычный ИИ сажает летящего каждый ход, и так
        //посадка гасила бы подъём
        if(hop.active){
            unit.elevation = height;
            unit.updateBoosting(hop.rising);
        }
    }

    /** Всё, кроме высоты в подскоке. */
    private void drive(){
        dodging = dodge.step(brain, unit, hop.ready(brain, unit));
        if(dodging){
            //боевые решения остаются прежними: орудия бьют туда же, просто с другого места
            steering.clear();
            flight.clear();
            following = fleeing = flightRouting = going = awaiting = sliding = mending = attending = defending = false;
            faceTarget();
            watch.update(Time.delta, unit.x, unit.y, false);
            return;
        }
        steering.clear();
        flight.clear();
        following = fleeing = kiting = flightRouting = going = awaiting = assaulting = sliding = mending = attending = false;
        defending = false;
        Building previous = prey;
        prey = null;
        act(previous);
        //занят другим - выбранная турель забыта, и оружие снова наводится как обычно
        if(!kiting) kite.drop();
        //стоящий у пролома и бьющий по нему не застрял
        if(steering.routing && !steering.holding && !(assaulting && wallClear && !sliding)) going = true;
        watch.update(Time.delta, unit.x, unit.y, going);
    }

    private void act(@Nullable Building previous){
        Airdrop mission = ride.mission(brain);
        //налётчику (как и высаженному десантом) не до других затей: перелёт увёл бы его к ядру, а
        //отстрел турелей - в сторону
        boolean raiding = mission != null || brain.squads.raids.raiding(this, unit);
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
            if(!raiding && rotate()) return;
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
            if(raiding && raid(previous, mission)) return;
            if(!raiding && !leashed && guard()) return;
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
        assault();
        super.updateMovement();
    }

    /** Смена передовой: раненым - за спину лекаря, лекарю - дождаться раненого. @return false - ни то ни другое */
    private boolean rotate(){
        Unit medic = brain.squads.rotation.medicOf(this, unit);
        if(medic != null && mend.fallBack(this, unit, medic)){
            mending = true;
        }else{
            Unit patient = brain.squads.rotation.patientOf(this, unit);
            if(patient == null) return false;
            mend.attend(this, unit, patient, brain.squads.dangerousAt(unit.team, false,
                brain.squads.toughnessFor(this, unit), unit.x, unit.y));
            attending = true;
        }
        going = mend.walking;
        flight.settle(this, unit, !mend.walking);
        return true;
    }

    /** Позваны отбивать свою базу. @return false - не позваны или дороги туда нет */
    private boolean guard(){
        Guards.Alarm alarm = brain.squads.guards.order(this, unit);
        if(alarm == null || !defence.step(this, unit, alarm)) return false;
        if(defence.foe != null) target = defence.foe;
        faceTarget();
        defending = true;
        going = defence.walking;
        flight.settle(this, unit, !defence.walking);
        return true;
    }

    /** Выбирает, какую постройку на дороге ломать вместе с соседями. */
    private void assault(){
        float reach = KiteSteering.reach(unit);
        if(!brain.uses(Tactic.breach) || reach <= 0f || (unit.isFlying() && !hop.active) || watch.fallingBack()) return;
        breachTimer -= Time.delta;
        //упала - следующую выбираем сразу
        if(breachTimer <= 0f || (breach.target != null && !breach.target.isValid())){
            breachTimer = breachTicks;
            brain.breaches.pick(unit, steering.field(unit, steering.toughness(this, unit)), reach, breach);
        }
        Building wall = breach.target;
        if(wall == null || !wall.isValid() || wall.team == unit.team) return;
        assaulting = true;
        wallClear = Breaches.clear(unit, wall);
        boolean canHit = wallClear && Breaches.inReach(unit, wall, reach);
        noShot = canHit ? 0f : noShot + Time.delta;
        //упёрся, а до общей цели не достать - заходит к ней с лицевой стороны
        sliding = breach.atWall && !canHit;
    }

    /** Стена, на которую пока незачем тратить огонь: идём ломать другую. */
    private boolean spared(Teamc found){
        return assaulting && noShot < patienceTicks && found instanceof Building build && build != breach.target
            && build.block.group == BlockGroup.walls;
    }

    /** Куда двигаться, чтобы выйти на выстрел: в точку перед свободной гранью цели, а оттуда - к ней. */
    private void approach(Building wall){
        int front = -1;
        float best = Float.MAX_VALUE;
        for(Point2 side : Geometry.d4){
            //первая клетка за краем блока с этой стороны
            int edge = wall.block.size / 2 + 1;
            Tile tile = world.tile(wall.tileX() + side.x * edge, wall.tileY() + side.y * edge);
            if(tile == null || tile.solid()) continue;
            float d = unit.dst2(tile.worldx(), tile.worldy());
            if(d < best){
                best = d;
                front = tile.pos();
            }
        }
        if(front >= 0){
            Tile tile = world.tile(front);
            slide.set(tile.worldx() - wall.x, tile.worldy() - wall.y).setLength(standOff).add(wall.x, wall.y);
            if(!unit.within(slide.x, slide.y, tilesize)){
                slide.sub(unit.x, unit.y).setLength(prefSpeed());
                unit.movePref(slide);
                return;
            }
        }
        slide.set(wall).sub(unit).setLength(prefSpeed());
        unit.movePref(slide);
    }

    /** По общей цели бьёт всё, что до неё достаёт и в ней же и погаснет; юниты рядом по-прежнему важнее. */
    private void shootWall(){
        Building wall = breach.target;
        if(wall == null || !wall.isValid()) return;
        float rotation = unit.rotation - 90f;
        for(WeaponMount mount : unit.mounts){
            if(mount.shoot && spared(mount.target)) mount.shoot = false;
        }
        if(!wallClear || !shouldFire() || !shouldShoot()) return;
        for(WeaponMount mount : unit.mounts){
            Weapon weapon = mount.weapon;
            if(!KiteSteering.hitsGround(weapon) || !weapon.bullet.collidesTiles
                || (mount.shoot && mount.target instanceof Unit)) continue;
            float x = unit.x + Angles.trnsx(rotation, weapon.x, weapon.y),
                y = unit.y + Angles.trnsy(rotation, weapon.x, weapon.y);
            if(!wall.within(x, y, weapon.range() + wall.block.size * tilesize / 2f)) continue;
            force(mount, wall);
        }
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
        }else if(assaulting){
            shootWall();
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
    private boolean raid(@Nullable Building previous, @Nullable Airdrop mission){
        float reach = KiteSteering.reach(unit) * RaidRules.aimShare;
        if(reach <= 0f || brain.squads.charging(this, unit)) return false;
        prey = mission != null ? mission.target(unit, reach, previous)
            : brain.squads.raids.target(this, unit, reach, previous);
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
        Teamc found = super.findTarget(x, y, range, air, ground);
        //вместо ближайшей к себе постройки - общая цель пролома; вражеские юниты важнее
        Building wall = ground && assaulting && wallClear ? breach.target : null;
        if(!(found instanceof Unit) && wall != null && wall.isValid()
            && Mathf.within(x, y, wall.x, wall.y, range + wall.block.size * tilesize / 2f)){
            return wall;
        }
        return spared(found) ? null : found;
    }

    @Override
    public void pathfind(int pathTarget, boolean stopAtTargetTile, boolean avoidance){
        if(sliding && pathTarget == Pathfinder.fieldCore && breach.target != null){
            approach(breach.target);
            return;
        }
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
        return ride.mission(brain) == null;
    }

    @Override
    public Ride ride(){
        return ride;
    }

    @Override
    public boolean boardable(){
        //налётчика унесли бы к ядру, а высаженного - обратно
        return !fleeing && !following && !kiting && !mending && !attending && !flightRouting && !flight.up()
            && !defending
            && ride.mission(brain) == null && !brain.squads.raids.raiding(this, unit);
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
    public boolean canRotate(){
        //взлетевшему за спину лекаря не уйти: полётом правит своя тактика
        return !watch.fallingBack() && (!unit.isFlying() || hop.active) && !flight.up()
            && unit.type.flowfieldPathType != Pathfinder.costNone;
    }

    @Override
    public boolean canGuard(){
        return !watch.fallingBack();
    }

    /** Шёл ли на последнем ходу защищать свою базу. */
    public boolean defending(){
        return defending;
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

    /** Подскакивает ли сейчас от огня или садится после этого. */
    public boolean hopping(){
        return hop.active;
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

    public boolean dodging(){
        return dodging;
    }

    /** Отходил ли на последнем ходу раненым за спину лекаря. */
    public boolean mending(){
        return mending;
    }

    /** Дожидался ли на последнем ходу раненого как лекарь. */
    public boolean attending(){
        return attending;
    }

    /** Постройка, которую сейчас ломаем сообща, или null. */
    public @Nullable Building breachTarget(){
        return assaulting ? breach.target : null;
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
