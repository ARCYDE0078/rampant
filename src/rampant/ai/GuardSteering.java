package rampant.ai;

import arc.math.geom.*;
import arc.util.*;
import mindustry.entities.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Дорога пешего защитника к обидчику или к разбитой постройке: путь прокладывает тот же поиск игры,
 * что и для приказов юнитам, - он умеет обходить воду и стены по дороге к любому месту.
 */
final class GuardSteering{
    /** Пока цель не отошла на столько, дорогу ведём к прежней точке: каждый сдвиг - новый расчёт пути. */
    private static final float replan = 24f;
    private static final Vec2 move = new Vec2();

    private final Vec2 dest = new Vec2();
    private boolean aimed;
    /** Пытался ли на последнем ходу идти: дошедший и ждущий расчёта не застряли. */
    boolean walking;
    /** Обидчик, до которого этому юниту есть дело, или null. */
    @Nullable Teamc foe;

    /** @return false - дороги туда нет, пусть действует как обычно */
    boolean step(AIController ai, Unit unit, Guards.Alarm alarm){
        walking = false;
        foe = alarm.foe();
        if(foe != null && !Guards.hits(unit.type, foe)) foe = null;

        float x, y;
        if(foe != null){
            x = foe.getX();
            y = foe.getY();
            float size = foe instanceof Sized sized ? sized.hitSize() : 0f;
            if(unit.within(x, y, unit.type.range * GuardRules.aimShare + size / 2f)) return true;
        }else{
            x = alarm.x();
            y = alarm.y();
            if(unit.within(x, y, GuardRules.standRadius)) return true;
        }

        if(!aimed || !dest.within(x, y, replan)){
            dest.set(x, y);
            aimed = true;
        }
        var path = controlPath.getPathPosition(unit, dest);
        if(path.unreachable) return false;
        //пока путь считается, стоим
        if(!path.move) return true;
        move.set(path.dest).sub(unit);
        if(!move.isZero(0.1f)){
            unit.movePref(move.setLength(ai.prefSpeed()));
            walking = true;
        }
        return true;
    }
}
