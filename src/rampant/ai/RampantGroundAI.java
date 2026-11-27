package rampant.ai;

import arc.math.*;
import arc.util.*;
import mindustry.ai.types.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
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
    /** Стоял ли на последнем ходу, дожидаясь транспорта. */
    private boolean awaiting;
    private final StuckWatch watch = new StuckWatch();
    private final float[] probe = new float[2];
    /** kiting живёт до следующего хода: по нему же наводится оружие в начале следующего тика. */
    private boolean following, fleeing, kiting;
    /** Вёл ли на последнем ходу полёт: перелёт или посадка. */
    private boolean flightRouting;
    /** Идёт ли юнит сейчас по нашей воле - только это проверяет антизастревание. */
    private boolean going;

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
        act();
        //занят другим - выбранная турель забыта, и оружие снова наводится как обычно
        if(!kiting) kite.drop();
        if(steering.routing && !steering.holding) going = true;
        watch.update(Time.delta, unit.x, unit.y, going);
    }

    private void act(){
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
            if(brain.uses(Tactic.support)){
                Unit anchor = member.anchor();
                if(anchor != null){
                    if(brain.uses(Tactic.novaFlight) && FlightSteering.able(unit)){
                        if(flight.escorts(unit, anchor)){
                            steering.clear();
                            flight.escort(this, unit, anchor);
                            following = true;
                            return;
                        }
                        //отстали за стеной: сперва решаем, не перелететь ли, а дальше полетим уже к нему
                        if(flight.separated(unit, anchor) && flight.step(this, unit)){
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
            if(brain.uses(Tactic.kiting) && !brain.squads.charging(this, unit) && kite.step(this, unit)){
                kiting = true;
                going = kite.walking;
                Building turret = kite.aim(unit);
                if(turret != null) aimAt(turret);
                flight.settle(this, unit, !kite.walking);
                return;
            }
            if(brain.uses(Tactic.novaFlight) && FlightSteering.able(unit)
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

    /** Наводит на турель всё, что уже достаёт, не дожидаясь, пока игра сама перевыберет цель. */
    private void aimAt(Building turret){
        target = turret;
        for(WeaponMount mount : unit.mounts){
            if(!KiteSteering.hitsGround(mount.weapon)) continue;
            if(unit.within(turret, mount.weapon.range() + turret.block.size * tilesize / 2f)) mount.target = turret;
        }
    }

    @Override
    public Teamc findTarget(float x, float y, float range, boolean air, boolean ground){
        Building turret = kiting && ground ? kite.aim(unit) : null;
        if(turret != null && Mathf.within(x, y, turret.x, turret.y, range + turret.block.size * tilesize / 2f)){
            return turret;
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
        return !fleeing && !following && !kiting && !flightRouting && !flight.up();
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

    /** Эта турель, или null. */
    public @Nullable Building kiteTarget(){
        return kiting ? kite.aim(unit) : null;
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
