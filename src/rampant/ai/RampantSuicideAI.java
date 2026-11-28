package rampant.ai;

import arc.util.*;
import mindustry.entities.*;
import mindustry.ai.types.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

/** ИИ ползунов игры: бросаются на цель так же, но идут к ней в обход турелей и всей стаей. */
public class RampantSuicideAI extends SuicideAI implements SquadMember, Rider{
    private final Brain brain;
    private final GroundSteering steering;
    private final Member member = new Member(this);
    private final Ride ride = new Ride();
    /** Стоял ли на последнем ходу, дожидаясь транспорта. */
    private boolean awaiting;
    private final StuckWatch watch = new StuckWatch();
    private final Dodge dodge = new Dodge();
    private boolean dodging;

    public RampantSuicideAI(Brain brain){
        this.brain = brain;
        steering = new GroundSteering(brain);
    }

    /** Игра ведёт ползуна прямо отсюда, updateMovement у него не зовётся. */
    @Override
    public void updateUnit(){
        steering.clear();
        //кому есть кого подорвать, тот не ждёт и не уворачивается
        boolean busy = Units.closestTarget(unit.team, unit.x, unit.y, unit.range()) != null;
        awaiting = !busy && ride.awaited(brain, unit);
        dodging = !busy && !awaiting && dodge.step(brain, unit);
        if(awaiting || dodging){
            unit.controlWeapons(false, false);
        }else{
            super.updateUnit();
        }
        watch.update(Time.delta, unit.x, unit.y, steering.routing && !steering.holding && !awaiting && !dodging);
    }

    public boolean dodging(){
        return dodging;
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
        return true;
    }

    /** Ждал ли на последнем ходу транспорт. */
    public boolean awaiting(){
        return awaiting;
    }

    @Override
    public boolean canRetreat(){
        return false;
    }

    /** Отдельно в налёт ползуна не берут: это один взрыв. С маленьким отрядом он идёт заодно. */
    @Override
    public boolean canRaid(){
        return false;
    }

    @Override
    public Routes.Slot routeSlot(){
        return steering.slot;
    }

    public boolean routing(){
        return steering.routing;
    }

    public boolean holding(){
        return steering.holding;
    }

    public boolean fallingBack(){
        return watch.fallingBack();
    }
}
