package rampant.ai;

import mindustry.entities.units.*;

/** Наш ИИ летающего юнита, умеющего носить других. */
public interface Carrier extends UnitController{
    TransportSteering transport();
}
