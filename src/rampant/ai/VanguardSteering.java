package rampant.ai;

import arc.math.geom.*;
import mindustry.core.*;
import mindustry.gen.*;
import rampant.logic.*;
import rampant.path.*;

/** Щитоносец со сбитым щитом в движении: уходит за спину самого заднего из своих и держится там. */
final class VanguardSteering{
    private static final float standRadius = 10f, slowRadius = 24f;
    private static final Vec2 heading = new Vec2(), move = new Vec2();

    /** Пытался ли на последнем ходу куда-то идти: стоящий за спинами не застрял. */
    boolean walking;

    /** @return true - ход сделан (отходим или стоим за спинами); false - отстали, пусть ведёт обычная дорога */
    boolean step(RampantGroundAI ai, Unit unit, Unit cover, RouteField field){
        walking = false;
        int mine = steps(field, unit), theirs = steps(field, cover);
        if(mine == FieldSolver.unreachable || theirs == FieldSolver.unreachable) return false;
        VanguardRules.Rear place = VanguardRules.rear(mine, theirs);
        if(place == VanguardRules.Rear.follow) return false;
        //за спину не пройти - стоим, и свои сами уходят вперёд
        if(place == VanguardRules.Rear.fallBack){
            SupportSteering.heading(cover, heading);
            float gap = (cover.hitSize + unit.hitSize) / 2f + VanguardRules.rearGap;
            float x = cover.x - heading.x * gap, y = cover.y - heading.y * gap;
            if(DirectPath.passable(ai.mines(), unit, World.toTile(x), World.toTile(y))
                && DirectPath.clear(ai.mines(), unit, x, y)) go(ai, unit, x, y);
        }
        ai.faceTarget();
        return true;
    }

    private static int steps(RouteField field, Unit unit){
        int x = unit.tileX(), y = unit.tileY();
        if(x < 0 || y < 0 || x >= field.width || y >= field.height) return FieldSolver.unreachable;
        return field.stepsLeft(x + y * field.width);
    }

    private void go(RampantGroundAI ai, Unit unit, float x, float y){
        float distance = unit.dst(x, y);
        if(distance <= standRadius) return;
        walking = true;
        move.set(x - unit.x, y - unit.y).setLength(ai.prefSpeed() * Math.min(1f, distance / slowRadius));
        unit.movePref(move);
    }
}
