package rampant.ai;

import arc.math.geom.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import rampant.*;

/** Полёт осаждающего и его эскорта: к своему месту, не залезая под зенитки и не слипаясь. */
final class SiegeSteering{
    /** Ближе этого к месту считаем, что прибыли; с slowRadius сбавляем ход, чтобы не проскочить. */
    private static final float arriveRadius = 8f, slowRadius = 48f;
    /** Куда пробовать свернуть, огибая зенитки, и на сколько вперёд смотреть. */
    private static final float[] turns = {0f, 45f, -45f, 90f, -90f};
    private static final float lookAhead = 48f;
    private static final Vec2 move = new Vec2(), side = new Vec2(), out = new Vec2();

    private SiegeSteering(){}

    /** @return true - уже на месте и висит */
    static boolean fly(Brain brain, AIController ai, Unit unit, float x, float y){
        float left = unit.dst(x, y);
        boolean there = left <= arriveRadius;
        move.set(x - unit.x, y - unit.y).setLength(there ? 0f : ai.prefSpeed() * Math.min(1f, left / slowRadius));

        if(brain.squads.perimeter.wayOut(unit, out)){
            //сперва выйти из-под огня, и только если дорога к месту уводит оттуда же - лететь по ней
            if(there || move.dot(out) <= 0f) move.set(out).setLength(ai.prefSpeed());
            there = false;
        }else if(!there){
            skirt(brain, unit, move);
        }
        if(there) return true;

        SpreadSteering.apply(brain, unit, move);
        unit.movePref(move);
        return false;
    }

    /** Впереди зенитки - берём в сторону, насколько нужно, но не назад. */
    private static void skirt(Brain brain, Unit unit, Vec2 way){
        for(float turn : turns){
            side.set(way).rotate(turn).setLength(lookAhead).add(unit);
            if(brain.squads.perimeter.covered(unit, side.x, side.y)) continue;
            way.rotate(turn);
            return;
        }
        //обойти нечем: впереди сплошь огонь, ждём на краю
        way.setZero();
    }
}
