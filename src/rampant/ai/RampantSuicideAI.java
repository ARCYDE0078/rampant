package rampant.ai;

import mindustry.ai.types.*;
import rampant.*;
import rampant.path.*;

/** ИИ ползунов игры: бросаются на цель так же, но идут к ней в обход турелей. */
public class RampantSuicideAI extends SuicideAI implements Routes.Routed{
    private final GroundSteering steering;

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
    public Routes.Slot routeSlot(){
        return steering.slot;
    }

    public boolean routing(){
        return steering.routing;
    }
}
