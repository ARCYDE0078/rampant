package rampant.ai;

import mindustry.ai.types.*;
import rampant.*;
import rampant.path.*;

/** ИИ летающей поддержки Эрекира: тот же, но с перевозкой наземных, когда есть кого везти. */
public class RampantFollowAI extends FlyingFollowAI implements Carrier, Routes.Routed{
    private final TransportSteering transport;

    public RampantFollowAI(Brain brain){
        transport = new TransportSteering(brain);
    }

    @Override
    public void updateMovement(){
        if(!transport.step(this, unit, true)) super.updateMovement();
    }

    @Override
    public TransportSteering transport(){
        return transport;
    }

    @Override
    public Routes.Slot routeSlot(){
        return transport.slot;
    }
}
