package rampant.ai;

import arc.math.geom.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import rampant.*;
import rampant.squad.*;

/**
 * Шаг отступающего: по дорогам убежища к ближайшему безопасному месту. Добежавший стоит и
 * отстреливается - стрельбу ведёт обычный прицел юнита.
 */
final class RetreatSteering{
    private static final Vec2 move = new Vec2();
    private static final float[] next = new float[2];

    private RetreatSteering(){}

    /**
     * @return false - отсюда до убежища дороги нет, а на месте оставаться опасно: пусть юнит
     * действует как обычно
     */
    static boolean step(Brain brain, SquadMember owner, AIController ai, Unit unit, Refuge refuge){
        if(!refuge.arrived(unit.x, unit.y)){
            if(refuge.next(unit.x, unit.y, next)){
                move.set(next[0], next[1]).sub(unit.x, unit.y);
                if(!move.isZero(0.1f)) unit.movePref(move.setLength(ai.prefSpeed()));
            }else if(brain.squads.dangerousAt(unit.team, unit.type.flying,
                brain.squads.toughnessFor(owner, unit), unit.x, unit.y)){
                return false;
            }
        }
        ai.faceTarget();
        return true;
    }
}
