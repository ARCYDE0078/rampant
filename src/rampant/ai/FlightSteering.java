package rampant.ai;

import arc.math.geom.*;
import arc.util.*;
import mindustry.core.*;
import mindustry.gen.*;
import mindustry.world.*;
import mindustry.world.meta.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Полёт тех, кто умеет взлетать (ветка новы): над стеной огня или напрямик через воду и стены.
 * <p>
 * Высоту здесь держим сами и тогда, когда ведёт что-то другое: обычный ИИ сажает летящего на любую
 * несплошную клетку, и над глубокой водой юнит после этого тонет.
 */
final class FlightSteering{
    private static final float decideTicks = 20f;
    /** Взлетев, столько не передумываем, а сев, столько не взлетаем: иначе юнит прыгал бы вверх-вниз. */
    private static final float airTicks = 90f, restTicks = 120f;
    /** Садимся, когда ядро уже в стольких долях дальности: в полёте стрелять нельзя. */
    private static final float landShare = 0.8f;
    /** На сколько крупных клеток вперёд смотреть и в каком радиусе (в тайлах) искать, где сесть. */
    private static final int lookAhead = 3, searchRadius = 8;
    private static final float standRadius = 12f, followGap = 8f, reachShare = 0.7f;
    private static final Vec2 spot = new Vec2(), move = new Vec2(), heading = new Vec2();

    private final Brain brain;
    private final GroundSteering ground;
    private final FlightRules.Outlook outlook = new FlightRules.Outlook();
    /** Хотим ли быть в воздухе. Сам юнит поднимается и садится не мгновенно. */
    private boolean up;
    private float decideTimer, sinceChange = restTicks;
    /** Юнит сейчас в подскоке (см. {@link HopSteering}): оторвался от земли, но для нас идёт пешком. */
    boolean hopping;
    /** Воздушное поле, по которому летели на последнем ходу, или null. */
    @Nullable Routes.Slot slot;
    private @Nullable Routes.Slot ready;

    FlightSteering(Brain brain, GroundSteering ground){
        this.brain = brain;
        this.ground = ground;
    }

    static boolean able(Unit unit){
        return unit.type.canBoost && !unit.type.flying;
    }

    static boolean airborne(Unit unit){
        return !unit.isGrounded();
    }

    /** Можно ли тут стоять на ногах, ничем не рискуя. */
    static boolean landable(Unit unit, @Nullable Tile tile){
        if(tile == null || tile.solid()) return false;
        var floor = tile.floor();
        return !(floor.isDeep() && unit.type.canDrown) && !(floor.damageTaken > 0f);
    }

    /** В воздухе всерьёз, а не в коротком подскоке. */
    private boolean aloft(Unit unit){
        return !hopping && airborne(unit);
    }

    /** Хочет ли юнит лететь. */
    boolean up(){
        return up;
    }

    /** Новый ход: пока никуда не летим. */
    void clear(){
        slot = null;
        decideTimer -= Time.delta;
        sinceChange += Time.delta;
    }

    /** Ведёт полёт, если лететь стоит или юнит ещё не сел. @return false - пусть идёт пешком */
    boolean step(RampantGroundAI ai, Unit unit){
        if(decideTimer <= 0f){
            decideTimer = decideTicks;
            decide(ai, unit);
        }
        if(!up && !aloft(unit)) return false;
        cruise(ai, unit);
        hold(unit, up);
        return true;
    }

    /**
     * Юнитом занято другое (отступление, опекаемый, расстрел турели): оно ведёт по горизонтали,
     * а здесь только садимся, где можно.
     *
     * @param standing никуда не идёт - тогда с негодного места надо самим уйти туда, где можно сесть
     */
    void settle(RampantGroundAI ai, Unit unit, boolean standing){
        set(false);
        if(!able(unit) || !aloft(unit)) return;
        if(standing && !landable(unit, unit.tileOn()) && landing(unit)) fly(ai, unit, spot.x, spot.y);
        hold(unit, false);
    }

    /**
     * Дальше поведёт обычный ИИ. @return true - сажать сейчас нельзя, этот ход пришлось долетать самим
     */
    boolean glide(RampantGroundAI ai, Unit unit){
        set(false);
        if(!able(unit) || !aloft(unit) || landable(unit, unit.tileOn())) return false;
        cruise(ai, unit);
        hold(unit, false);
        return true;
    }

    /** Лететь ли саппорту за опекаемым вместо того, чтобы идти за ним. */
    boolean escorts(Unit unit, Unit anchor){
        //опекаемый перелетает - и мы следом, пешком за ним не угнаться
        if(able(anchor) && anchor.isFlying() && !hopping(anchor)) return true;
        //уже в воздухе - долетаем до него самого: сев раньше, остались бы по ту сторону стены и пошли в обход под огнём
        return aloft(unit) && !(unit.within(anchor, reach(unit))
            && landable(unit, unit.tileOn()) && walkable(unit, anchor));
    }

    private static boolean hopping(Unit unit){
        return unit.controller() instanceof RampantGroundAI ai && ai.hopping();
    }

    /** Отрезан ли пеший саппорт от опекаемого: тот далеко, и напрямик до него не дойти. */
    boolean separated(Unit unit, Unit anchor){
        return !unit.within(anchor, reach(unit) * 2f) && !walkable(unit, anchor);
    }

    private static float reach(Unit unit){
        return Supports.auraReach(unit.type) * reachShare;
    }

    /** Можно ли пройти пешком по прямой: ни стен, ни глубины, ни жгучего пола. */
    private static boolean walkable(Unit unit, Unit to){
        return !World.raycast(unit.tileX(), unit.tileY(), to.tileX(), to.tileY(),
            (x, y) -> !landable(unit, world.tile(x, y)));
    }

    /** Саппорт в полёте за опекаемым: за летящим держится у него за спиной, к севшему летит напрямую. */
    void escort(RampantGroundAI ai, Unit unit, Unit anchor){
        set(true);
        if(!anchor.vel.isZero(0.1f)){
            heading.set(anchor.vel).nor();
        }else{
            Building core = anchor.closestEnemyCore();
            if(core == null) heading.setZero();
            else heading.set(core.x - anchor.x, core.y - anchor.y).nor();
        }
        //место за спиной у севшего может прийтись на стену, которую он только что перелетел
        float gap = anchor.isFlying() ? Math.min(reach(unit), anchor.hitSize / 2f + unit.hitSize / 2f + followGap) : 0f;
        float x = anchor.x - heading.x * gap, y = anchor.y - heading.y * gap;
        if(!unit.within(x, y, standRadius)) fly(ai, unit, x, y);
        hold(unit, true);
        ai.faceTarget();
    }

    private static void hold(Unit unit, boolean wantUp){
        //над негодным местом не снижаемся, что бы мы ни хотели
        unit.updateBoosting(wantUp || !landable(unit, unit.tileOn()));
    }

    private static void fly(RampantGroundAI ai, Unit unit, float x, float y){
        move.set(x - unit.x, y - unit.y);
        if(move.isZero(0.1f)) return;
        move.setLength(ai.prefSpeed() * Math.min(1f, move.len() / standRadius));
        unit.movePref(move);
        unit.lookAt(move.angle());
    }

    /** Летит по воздушной дороге к ядру; идущему на посадку над негодным местом - к ближайшему годному. */
    private void cruise(RampantGroundAI ai, Unit unit){
        if(!up && !landable(unit, unit.tileOn()) && nearCore(unit, 2f) && landing(unit)){
            fly(ai, unit, spot.x, spot.y);
            return;
        }

        RouteField field = airField(unit, ground.toughness(ai, unit));
        if(field != null){
            int width = field.width;
            int node = IntelGrid.cellOf(unit.x, width) + IntelGrid.cellOf(unit.y, field.height) * width;
            boolean arrived = field.owner[node] < 0;
            for(int i = 0; i < lookAhead && !arrived; i++){
                int next = field.next(node % width, node / width);
                if(next < 0 || next == node) arrived = true;
                else node = next;
            }
            if(!arrived){
                fly(ai, unit, IntelGrid.center(node % width), IntelGrid.center(node / width));
                return;
            }
        }
        Building core = unit.closestEnemyCore();
        if(core != null) fly(ai, unit, core.x, core.y);
    }

    /** Ближайшее место для посадки (в spot); из равно близких - то, что ближе к ядру противника. */
    private static boolean landing(Unit unit){
        Building core = unit.closestEnemyCore();
        int cx = unit.tileX(), cy = unit.tileY();
        for(int r = 1; r <= searchRadius; r++){
            float best = Float.MAX_VALUE;
            for(int dx = -r; dx <= r; dx++){
                for(int dy = -r; dy <= r; dy++){
                    if(Math.max(Math.abs(dx), Math.abs(dy)) != r) continue;
                    Tile tile = world.tile(cx + dx, cy + dy);
                    if(!landable(unit, tile)) continue;
                    float score = unit.dst2(tile) + (core == null ? 0f : core.dst2(tile) * 0.001f);
                    if(score < best){
                        best = score;
                        spot.set(tile.worldx(), tile.worldy());
                    }
                }
            }
            if(best < Float.MAX_VALUE) return true;
        }
        return false;
    }

    private static boolean nearCore(Unit unit, float times){
        Building core = unit.closestEnemyCore();
        return core != null && unit.within(core, unit.range() * landShare * times + core.block.size * tilesize / 2f);
    }

    private void set(boolean value){
        if(up == value) return;
        up = value;
        sinceChange = 0f;
    }

    private void decide(RampantGroundAI ai, Unit unit){
        Intel intel = brain.intel(unit.team);
        if(intel == null || unit.closestEnemyCore() == null || nearCore(unit, 1f)){
            set(false);
            return;
        }
        Tile tile = unit.tileOn();
        if(up){
            //над негодным местом не передумываем: сесть всё равно некуда, а метаться туда-сюда незачем
            if(sinceChange < airTicks || !landable(unit, tile)) return;
        }else if(!aloft(unit)){
            if(sinceChange < restTicks) return;
            //отряд копится - не улетаем от своих
            Squad squad = ai.member().squad();
            if(squad != null && squad.state() == Squad.State.gather) return;
        }

        int toughness = ground.toughness(ai, unit);
        RouteField land = ground.field(unit, toughness);
        RouteField air = airField(unit, toughness);
        if(land == null || air == null || tile == null
            || intel.grid.width != air.width || intel.grid.height != air.height) return;

        int cell = intel.grid.index(unit.x, unit.y);
        if(!FlightRules.traceAir(air, intel.grid, toughness, cell, outlook)){
            set(false);
            return;
        }
        FlightRules.traceGround(land, intel.grid, toughness, tile.x, tile.y, outlook);
        float boost = unit.type.boostMultiplier;
        set(up ? FlightRules.stayUp(outlook, boost) : FlightRules.takeOff(outlook, boost));
    }

    /** Воздушное поле к ядрам; пока новое ещё считается, годится прежнее. */
    private @Nullable RouteField airField(Unit unit, int toughness){
        slot = brain.routes.air(unit.team, BlockFlag.core, toughness);
        RouteField field = slot.field();
        if(field != null){
            ready = slot;
        }else if(ready != null && ready.team == unit.team){
            field = ready.field();
        }
        return field;
    }
}
