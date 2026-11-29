package rampant.ai;

import arc.math.geom.*;
import arc.util.*;
import mindustry.*;
import mindustry.ai.*;
import mindustry.async.*;
import mindustry.core.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.world.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;
import rampant.util.*;

import static mindustry.Vars.*;

/**
 * Шаг наземного юнита по нашему маршруту вместо игрового пути к ядру. Повторяет
 * AIController.pathfind, только клетку берёт из своего поля. Здесь же юнит останавливается
 * дожидаться отряда перед огнём и бежит напрямик в свой пролом.
 */
final class GroundSteering{
    /** Насколько пролом может быть «позади» по стоимости дороги, чтобы к нему всё ещё свернуть. */
    private static final int rushDetour = 15;
    /** Насколько клеток вперёд постройка на дороге считается загородившей её. */
    private static final int blockLookAhead = 2;
    /** А насколько вперёд её уже пора расстреливать: так помогают и стоящие в очереди за передними. */
    private static final int clearLookAhead = 5;
    private static final Vec2 move = new Vec2();

    private final Brain brain;
    Routes.Slot slot;
    /** Что было на последнем ходу: шли по нашему маршруту, ждали своих, бежали в пролом. */
    boolean routing, holding, rushing;
    /** Притормозил ли на последнем ходу, пропуская вперёд свой передний ряд. */
    boolean trailing;
    /** Стоял ли на последнем ходу у края тяжёлой турели, пропуская вперёд приманки. */
    boolean baiting;
    /** Вражеская постройка на ближайших клетках дороги по итогам последнего хода, или null. */
    @Nullable Building obstacle;
    /** Последнее поле, по которому уже ходили: выручает, пока для нового ещё идёт расчёт. */
    private @Nullable Routes.Slot ready;

    GroundSteering(Brain brain){
        this.brain = brain;
    }

    void clear(){
        slot = null;
        routing = holding = rushing = trailing = baiting = false;
        obstacle = null;
    }

    /**
     * Поле для этого юнита. Отряд сменил живучесть - нужно другое поле, а оно будет только после
     * расчёта; до тех пор идём по прежнему, а не сворачиваем на игровую дорогу под турели.
     */
    @Nullable RouteField field(Unit unit, int toughness){
        int costType = unit.type.flowfieldPathType;
        boolean breaker = Arms.breaker(unit);
        //основные силы клещей идут не общей дорогой, а своей, в обход; налётчики и высаженные
        //десантом - к своим целям
        slot = null;
        if(unit.controller() instanceof Rider rider){
            Airdrop mission = rider.ride().mission(brain);
            if(mission != null) slot = brain.airdrops.groundSlot(mission, costType, toughness, breaker);
        }
        if(slot == null && unit.controller() instanceof SquadMember member){
            slot = brain.squads.pincers.slot(member, unit, costType, toughness);
            if(slot == null) slot = brain.squads.raids.slot(member, unit, costType, toughness);
        }
        if(slot == null) slot = brain.routes.ground(unit.team, costType, toughness, breaker);
        RouteField field = slot.field();
        if(field != null){
            ready = slot;
        }else if(ready != null && ready.team == unit.team && ready.costType == costType){
            field = ready.field();
        }
        return field != null && field.width == world.width() && field.height == world.height() ? field : null;
    }

    /** По какой живучести выбирать дорогу: отряд решает сообща. */
    int toughness(AIController ai, Unit unit){
        return ai instanceof SquadMember member ? brain.squads.toughnessFor(member, unit)
            : ThreatCost.toughness(unit.type.health);
    }

    /** @return true - шаг сделан по маршруту (или решено стоять); false - пусть ведёт игра */
    boolean step(AIController ai, Unit unit, int pathTarget, boolean stopAtTargetTile, boolean avoidance){
        clear();
        if(pathTarget != Pathfinder.fieldCore || !brain.uses(Tactic.groundAvoid)) return false;

        int costType = unit.type.flowfieldPathType;
        if(costType == Pathfinder.costNone) return false;
        SquadMember member = ai instanceof SquadMember squadMember ? squadMember : null;
        int toughness = toughness(ai, unit);

        RouteField field = field(unit, toughness);
        Tile tile = unit.tileOn();
        if(field == null || tile == null) return false;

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
        obstacle = ahead(unit, field, tile, clearLookAhead);

        float pace = 1f;
        if(member != null){
            boolean rally = brain.uses(Tactic.rally), form = brain.uses(Tactic.spread);
            boolean safeHere = true, front = false;
            if(rally || form || brain.uses(Tactic.midline)){
                safeHere = !brain.squads.dangerousAt(unit.team, false, toughness, unit.x, unit.y);
                front = firingAhead(unit, field, tile, toughness);
            }
            if(rally && brain.squads.hold(member, unit, safeHere, front)){
                holding = true;
                return true;
            }
            if(rush(ai, member, unit, field, tile)){
                rushing = true;
                return true;
            }
            //застрявшим ожидание не считается, поэтому это тоже «стоим по делу»
            if(brain.squads.baitHold(member, unit, field, tile, world.tiles.geti(next))){
                holding = baiting = true;
                return true;
            }
            //строй нужен только у огня: на пустой дороге он лишь задерживал бы
            if(form && (front || !safeHere)) pace = brain.squads.formationPace(member, unit, field, tile.x, tile.y);
            //щитоносцы идут впереди всю дорогу, а не только у огня
            pace = Math.min(pace, brain.squads.vanguard.pace(member, unit, field, tile.x, tile.y));
            //а сбивающий снаряды и бьющий издалека - в середине
            pace = Math.min(pace,
                brain.squads.midline.pace(member, unit, field, tile.x, tile.y, safeHere, front));
            trailing = pace < 1f;
        }

        Tile target = world.tiles.geti(next);
        if(target == tile && stopAtTargetTile) return true;
        //как и игра: наземный юнит сам не шагает в опасную клетку
        if(costType == Pathfinder.costGround && target.dangerous() && !tile.dangerous()) return true;
        if(!unit.canPass(target.x, target.y)) return true;

        move.trns(unit.angleTo(target.worldx(), target.worldy()), ai.prefSpeed() * pace);
        SpreadSteering.apply(brain, unit, move);
        unit.movePref(move);
        return true;
    }

    /** Вражеская постройка, загородившая юниту ближайшие клетки его маршрута, или null. */
    @Nullable Building blocker(AIController ai, Unit unit){
        RouteField field = field(unit, toughness(ai, unit));
        Tile tile = unit.tileOn();
        return field == null || tile == null ? null : ahead(unit, field, tile, blockLookAhead);
    }

    private static @Nullable Building ahead(Unit unit, RouteField field, Tile tile, int steps){
        int width = field.width;
        int node = tile.x + tile.y * width;
        for(int i = 0; i < steps; i++){
            int next = field.next(node % width, node / width);
            if(next < 0 || next == node) break;
            node = next;
            Tile ahead = world.tiles.geti(node);
            //шагающие на лапах перешагивают постройки: им такая не преграда
            if(ahead.build != null && ahead.build.team != unit.team && ahead.solid()
                && !unit.canPass(ahead.x, ahead.y)) return ahead.build;
        }
        return null;
    }

    /** Стреляют ли прямо сейчас чуть дальше по дороге этого юнита. */
    private boolean firingAhead(Unit unit, RouteField field, Tile tile, int toughness){
        boolean front = false;
        int width = field.width;
        int node = tile.x + tile.y * width;
        for(int i = 0; i < SquadRules.groundLookAhead && !front; i++){
            int next = field.next(node % width, node / width);
            if(next < 0 || next == node) break;
            node = next;
            front = brain.squads.firingAt(unit.team, false, toughness,
                (node % width) * tilesize, (node / width) * tilesize);
        }
        return front;
    }

    private boolean rush(AIController ai, SquadMember member, Unit unit, RouteField field, Tile tile){
        Hotspots.Spot spot = brain.squads.rushTarget(member, unit);
        if(spot == null) return false;
        int x = World.toTile(spot.x()), y = World.toTile(spot.y());
        if(x < 0 || y < 0 || x >= field.width || y >= field.height) return false;

        //назад по дороге к ядру не бежим: пролом где-то сбоку на окраине того не стоит
        int there = field.stepsLeft(x + y * field.width), here = field.stepsLeft(tile.x + tile.y * field.width);
        if(there == FieldSolver.unreachable || here == FieldSolver.unreachable || there - here > rushDetour) return false;
        if(!DirectPath.clear(brain.mines, unit, spot.x(), spot.y())) return false;

        move.trns(unit.angleTo(spot.x(), spot.y()), ai.prefSpeed());
        SpreadSteering.apply(brain, unit, move);
        unit.movePref(move);
        return true;
    }
}
