package rampant.ai;

import arc.util.*;
import mindustry.gen.*;
import rampant.*;
import rampant.path.*;

import static mindustry.Vars.*;

/** Что транспорт помнит о пассажире: кто за ним летит и до каких пор его не трогать. Живёт в его ИИ. */
public final class Ride{
    /** Носитель ближе этого - пассажир встаёт и ждёт, чтобы его не пришлось догонять. */
    private static final float waitRadius = 80f;

    @Nullable Unit carrier;
    /** До этого тика игры не подбирать: недавно высадили или так и не смогли взять. */
    private double restUntil;

    boolean resting(){
        return state.tick < restUntil;
    }

    void rest(float ticks){
        carrier = null;
        restUntil = state.tick + ticks;
    }

    /** Летит ли за этим пассажиром кто-то ещё, кроме except. Брошенная заявка сама перестаёт считаться. */
    boolean claimed(Unit rider, @Nullable Unit except){
        Unit c = carrier;
        return c != null && c != except && c.isAdded() && !c.dead
            && c.controller() instanceof Carrier other && other.transport().pick() == rider;
    }

    /** За пассажиром вот-вот прилетят и стоять тут не опасно - пора остановиться. */
    boolean awaited(Brain brain, Unit rider){
        return claimed(rider, null) && carrier.within(rider, waitRadius)
            && !brain.squads.dangerousAt(rider.team, false, ThreatCost.toughness(rider.type.health), rider.x, rider.y);
    }
}
