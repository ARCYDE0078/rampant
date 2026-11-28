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
    /** Задание высаженного прицельным десантом и до какого тика игры оно в силе. */
    private @Nullable Airdrop mission;
    private double missionUntil;
    /** Уже ходил в десант. */
    private boolean deployed;

    /**
     * Ради такого пассажира второй раз за оборону не летят, а то уцелевшего носитель после отдыха
     * подбирал бы тут же и ставил обратно, снова и снова. К ядру его везут как обычно.
     */
    boolean deployed(){
        return deployed;
    }

    void assign(Airdrop drop, double until){
        deployed = true;
        mission = drop;
        missionUntil = until;
    }

    /**
     * Что высаженному велено разгромить, или null: задания не было, оно выполнено, вышло время или
     * тактику выключили. Кончившееся задание уже не возвращается.
     */
    public @Nullable Airdrop mission(Brain brain){
        if(mission != null && (state.tick >= missionUntil || !brain.airdrops.usable() || !mission.alive(brain))){
            mission = null;
        }
        return mission;
    }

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
