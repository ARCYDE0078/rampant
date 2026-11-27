package rampant.ai;

import arc.math.geom.*;
import arc.util.*;
import mindustry.*;
import mindustry.ai.*;
import mindustry.async.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.world.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;

import static mindustry.Vars.*;

/**
 * Шаг наземного юнита по нашему маршруту вместо игрового пути к ядру. Повторяет
 * AIController.pathfind, только клетку берёт из своего поля.
 */
final class GroundSteering{
    private static final Vec2 move = new Vec2();

    private final Brain brain;
    Routes.Slot slot;
    /** Сделан ли последний шаг по нашему маршруту. */
    boolean routing;

    GroundSteering(Brain brain){
        this.brain = brain;
    }

    /** @return true - шаг сделан по маршруту (или решено стоять); false - пусть ведёт игра */
    boolean step(AIController ai, Unit unit, int pathTarget, boolean stopAtTargetTile, boolean avoidance){
        slot = null;
        routing = false;
        if(pathTarget != Pathfinder.fieldCore || !brain.uses(Tactic.groundAvoid)) return false;

        int costType = unit.type.flowfieldPathType;
        if(costType == Pathfinder.costNone) return false;
        slot = brain.routes.ground(unit.team, costType, ThreatCost.toughness(unit.type.health));

        RouteField field = slot.field();
        Tile tile = unit.tileOn();
        if(field == null || tile == null || field.width != world.width() || field.height != world.height()) return false;

        //обход толпы делаем сами по той же карте занятости: уходить при заторе на игровой путь нельзя,
        //иначе юниты метались бы между двумя маршрутами
        int[] crowd = null;
        if(avoidance && unit.id > 0 && unit.collisionLayer() == PhysicsProcess.layerGround){
            crowd = Vars.avoidance.getAvoidance();
            if(crowd != null && crowd.length != field.width * field.height) crowd = null;
        }

        int next = field.next(tile.x, tile.y, crowd, unit.id);
        //отсюда по нашему полю до цели не дойти (юнит на непроходимой клетке, отрезанный остров)
        if(next < 0) return false;
        routing = true;

        Tile target = world.tiles.geti(next);
        if(target == tile && stopAtTargetTile) return true;
        //как и игра: наземный юнит сам не шагает в опасную клетку
        if(costType == Pathfinder.costGround && target.dangerous() && !tile.dangerous()) return true;
        if(!unit.canPass(target.x, target.y)) return true;

        unit.movePref(move.trns(unit.angleTo(target.worldx(), target.worldy()), ai.prefSpeed()));
        return true;
    }
}
