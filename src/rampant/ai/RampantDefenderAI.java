package rampant.ai;

import mindustry.ai.types.*;
import rampant.*;
import rampant.path.*;

/** ИИ окта игры: так же прикрывает самого крепкого, но по дороге перевозит наземных. */
public class RampantDefenderAI extends DefenderAI implements Carrier, Routes.Routed{
    private final TransportSteering transport;

    public RampantDefenderAI(Brain brain){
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
