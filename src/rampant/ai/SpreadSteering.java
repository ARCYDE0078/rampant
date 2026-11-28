package rampant.ai;

import arc.func.*;
import arc.math.*;
import arc.math.geom.*;
import mindustry.core.*;
import mindustry.entities.*;
import mindustry.gen.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Под огнём турелей со взрывами юниты расходятся пошире, чтобы один снаряд не накрывал сразу всех. */
final class SpreadSteering{
    private static final Vec2 push = new Vec2(), away = new Vec2();
    private static final float[] result = new float[2];
    //обход соседей зовётся из каждого шага каждого юнита, поэтому без новых объектов; всё идёт в игровом потоке
    private static Unit self;
    private static float splash;
    private static final Cons<Unit> collect = SpreadSteering::collect;

    private SpreadSteering(){}

    /** Отводит скорость move от соседей, если сюда достаёт турель со взрывами. */
    static void apply(Brain brain, Unit unit, Vec2 move){
        if(!brain.uses(Tactic.spread)) return;
        Intel intel = brain.intel(unit.team);
        if(intel == null) return;
        boolean air = unit.isFlying();
        splash = intel.grid.sample(air ? intel.grid.splashAir : intel.grid.splashGround, unit.x, unit.y);
        if(splash < SpreadRules.minSplash) return;

        self = unit;
        push.setZero();
        float reach = SpreadRules.maxSpacing;
        Units.nearby(unit.team, unit.x - reach, unit.y - reach, reach * 2f, reach * 2f, collect);
        self = null;
        if(push.isZero()) return;

        SpreadRules.steer(move.x, move.y, push.x, push.y, result);
        //наземного в стену или в воду не отводим: там он застрял бы или утонул
        if(!air && !roomFor(brain.mines, unit, move, result[0], result[1])) return;
        move.set(result[0], result[1]);
    }

    /**
     * Мало посмотреть туда, куда повернул шаг: он отклонён от дороги чуть-чуть, щуп смотрит почти вперёд,
     * а юнит тем временем понемногу сползает вбок - на насыпи в клетку так и оказывается в воде.
     * Поэтому боковую часть отворота проверяем отдельно.
     */
    private static boolean roomFor(Mines mines, Unit unit, Vec2 road, float x, float y){
        float length2 = road.len2();
        if(length2 > 0f){
            float along = (x * road.x + y * road.y) / length2;
            if(!open(mines, unit, x - road.x * along, y - road.y * along)) return false;
        }
        return open(mines, unit, x, y);
    }

    private static boolean open(Mines mines, Unit unit, float dx, float dy){
        if(Mathf.len(dx, dy) < 0.001f) return true;
        float reach = unit.hitSize / 2f + tilesize / 2f;
        //у крупных щуп перелетает соседнюю клетку, а ров шириной в клетку замечать надо
        return openAt(mines, unit, dx, dy, reach) && (reach <= tilesize || openAt(mines, unit, dx, dy, tilesize));
    }

    private static boolean openAt(Mines mines, Unit unit, float dx, float dy, float reach){
        away.set(dx, dy).setLength(reach).add(unit.x, unit.y);
        int x = World.toTile(away.x), y = World.toTile(away.y);
        return (x == unit.tileX() && y == unit.tileY()) || DirectPath.passable(mines, unit, x, y);
    }

    private static void collect(Unit other){
        if(other == self || other.dead || other.isFlying() != self.isFlying()) return;
        float dx = self.x - other.x, dy = self.y - other.y;
        float distance = Mathf.len(dx, dy);
        float weight = SpreadRules.weight(distance, SpreadRules.spacing(splash, other.hitSize));
        if(weight <= 0f) return;
        if(distance < 0.5f){
            //стоят точка в точку - каждый уходит в свою сторону
            away.trns(self.id * 137.5f, weight);
            push.add(away);
        }else{
            push.add(dx / distance * weight, dy / distance * weight);
        }
    }
}
