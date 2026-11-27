package rampant.ai;

import arc.util.*;
import mindustry.ai.types.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

/** ИИ ползунов игры: бросаются на цель так же, но идут к ней в обход турелей и всей стаей. */
public class RampantSuicideAI extends SuicideAI implements SquadMember{
    private final Brain brain;
    private final GroundSteering steering;
    private final Member member = new Member(this);
    private final StuckWatch watch = new StuckWatch();

    public RampantSuicideAI(Brain brain){
        this.brain = brain;
        steering = new GroundSteering(brain);
    }

    @Override
    public void updateMovement(){
        steering.clear();
        super.updateMovement();
        watch.update(Time.delta, unit.x, unit.y, steering.routing && !steering.holding);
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
    public boolean canRetreat(){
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
