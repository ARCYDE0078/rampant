package rampant.ai;

import arc.math.geom.*;
import mindustry.ai.*;
import mindustry.core.*;
import mindustry.gen.*;
import mindustry.world.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/** Саппорт при опекаемом: держится у него за спиной, в радиусе своей ауры. */
final class SupportSteering{
    /** Ближе этого к своему месту - стоим, ближе slowRadius - подходим медленнее. */
    private static final float standRadius = 12f, slowRadius = 24f;
    private static final float followGap = 8f, reachShare = 0.7f;
    private static final Vec2 heading = new Vec2(), move = new Vec2();

    private final GroundSteering steering;
    /** Пытался ли на последнем ходу куда-то идти: добежавший до места стоит, и это не застревание. */
    boolean walking;

    SupportSteering(GroundSteering steering){
        this.steering = steering;
    }

    /** @return false - вести юнита за опекаемым не получается, пусть действует обычный ИИ */
    boolean follow(RampantGroundAI ai, Unit unit, Unit anchor){
        steering.clear();
        walking = false;
        if(unit.type.flowfieldPathType == Pathfinder.costNone) return false;

        float gap = Math.min(Supports.auraReach(unit.type) * reachShare,
            anchor.hitSize / 2f + unit.hitSize / 2f + followGap);
        heading(anchor, heading);
        float x = anchor.x - heading.x * gap, y = anchor.y - heading.y * gap;
        //за спиной стена или вода - подходим к самому опекаемому
        if(!DirectPath.passable(ai.mines(), unit, World.toTile(x), World.toTile(y))){
            x = anchor.x;
            y = anchor.y;
        }

        float distance = unit.dst(x, y);
        if(distance > standRadius){
            if(DirectPath.clear(ai.mines(), unit, x, y)){
                walking = true;
                move.set(x - unit.x, y - unit.y).setLength(ai.prefSpeed() * Math.min(1f, distance / slowRadius));
                unit.movePref(move);
            }else if(!approach(ai, unit, anchor)){
                return false;
            }
        }

        ai.faceTarget();
        return true;
    }

    /** Куда идёт юнит: по его дороге, а без неё - в сторону ядра противника. */
    static void heading(Unit anchor, Vec2 out){
        Tile tile = anchor.tileOn();
        if(tile != null && anchor.controller() instanceof Routes.Routed routed){
            Routes.Slot slot = routed.routeSlot();
            RouteField field = slot == null || slot.air ? null : slot.field();
            if(field != null && field.width == world.width() && field.height == world.height()){
                int next = field.next(tile.x, tile.y);
                if(next >= 0 && next != tile.x + tile.y * field.width){
                    out.set(next % field.width - tile.x, next / field.width - tile.y).nor();
                    return;
                }
            }
        }
        Building core = anchor.closestEnemyCore();
        if(core == null) out.setZero();
        else out.set(core.x - anchor.x, core.y - anchor.y).nor();
    }

    /** Напрямик нельзя: если мы позади - догоняем по дороге, если впереди - ждём на месте. */
    private boolean approach(RampantGroundAI ai, Unit unit, Unit anchor){
        RouteField field = steering.field(unit, steering.toughness(ai, unit));
        Tile tile = unit.tileOn(), other = anchor.tileOn();
        if(field == null || tile == null || other == null) return false;
        int mine = field.stepsLeft(tile.x + tile.y * field.width),
            theirs = field.stepsLeft(other.x + other.y * field.width);
        if(mine != FieldSolver.unreachable && (theirs == FieldSolver.unreachable || mine > theirs)){
            walking = true;
            ai.pathfind(Pathfinder.fieldCore, true, false);
        }
        return true;
    }
}
