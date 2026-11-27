package rampant.ai;

import mindustry.ai.types.*;
import rampant.*;
import rampant.path.*;

/** Обычный наземный ИИ игры, но дорогу к ядру выбирает в обход турелей. */
public class RampantGroundAI extends GroundAI implements Routes.Routed{
    private final GroundSteering steering;

    public RampantGroundAI(Brain brain){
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

    /** Шёл ли юнит по нашему маршруту на последнем ходу. */
    public boolean routing(){
        return steering.routing;
    }
}
