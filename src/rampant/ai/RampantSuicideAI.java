package rampant.ai;

import mindustry.ai.types.*;
import rampant.*;
import rampant.path.*;
import rampant.squad.*;

/** ИИ ползунов игры: бросаются на цель так же, но идут к ней в обход турелей и всей стаей. */
public class RampantSuicideAI extends SuicideAI implements SquadMember{
    private final GroundSteering steering;
    private final Member member = new Member(this);

    public RampantSuicideAI(Brain brain){
        steering = new GroundSteering(brain);
    }

    @Override
    public void pathfind(int pathTarget, boolean stopAtTargetTile, boolean avoidance){
        if(!steering.step(this, unit, pathTarget, stopAtTargetTile, avoidance)){
            super.pathfind(pathTarget, stopAtTargetTile, avoidance);
        }
    }

    @Override
    public Member member(){
        return member;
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
}
