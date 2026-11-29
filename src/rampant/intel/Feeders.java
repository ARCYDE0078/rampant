package rampant.intel;

import arc.struct.*;
import arc.util.*;
import mindustry.gen.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.distribution.*;
import mindustry.world.blocks.liquid.*;
import mindustry.world.consumers.*;

import static mindustry.Vars.*;

/**
 * Чем кормятся турели противника: участки конвейеров, труб и мостов, по которым к ним сейчас что-то
 * может идти. Обход идёт от турелей против потока, по тем же правилам, по каким блоки передают груз.
 * Участок считается, только если за ним есть откуда брать (бур, завод, насос, разгрузчик) или цепь
 * уходит дальше {@link #maxDepth} звеньев: оставшийся после разрыва хвост уже никого не кормит.
 */
public final class Feeders{
    /** Дальше стольких звеньев от турели не смотрим: чтобы стоять вне огня дальнобойной, резать надо далеко. */
    public static final int maxDepth = 48;
    private static final float refreshTicks = 60f;
    private static final byte items = 0, liquids = 1;

    /** Один участок подвоза. */
    public static final class Feeder{
        public final Building build;
        /** Звеньев до турели: 1 - соседний с ней. */
        public final int depth;
        /** Следующее звено по ходу груза, или null - дальше сама турель. */
        private final @Nullable Feeder next;
        /** Турель, к которой ведёт цепь. */
        public final Building turret;

        private final byte kind;
        /** У перекрёстка - в какую сторону от него идти против потока; иначе -1. */
        private final int straight;
        private final IntSeq downstream = new IntSeq(false, 2);
        private boolean supplied, fed;

        private Feeder(Building build, byte kind, int straight, int depth, @Nullable Feeder next, Building turret){
            this.build = build;
            this.kind = kind;
            this.straight = straight;
            this.depth = depth;
            this.next = next;
            this.turret = turret;
        }

        /** Цела ли цепь от этого участка до турели. */
        public boolean intact(){
            for(Feeder f = this; f != null; f = f.next){
                if(!alive(f.build)) return false;
            }
            return alive(turret);
        }

        private static boolean alive(Building build){
            return build.isValid() && build.tile.build == build;
        }
    }

    /** Все обойдённые участки в порядке удаления от турелей. */
    private final Seq<Feeder> seen = new Seq<>();
    private final Seq<Feeder> found = new Seq<>();
    private final IntIntMap index = new IntIntMap();
    private float builtAt = -refreshTicks;
    private boolean builtRecon;

    /** Участки подвоза. Пересчитываются не чаще раза в секунду; цела ли цепь, проверяет {@link Feeder#intact()}. */
    public Seq<Feeder> list(Intel intel, boolean recon){
        if(recon != builtRecon || Time.time - builtAt >= refreshTicks || Time.time < builtAt){
            builtAt = Time.time;
            builtRecon = recon;
            build(intel, recon);
        }
        return found;
    }

    /** Забыть всё: следующий запрос обойдёт заново. */
    public void clear(){
        seen.clear();
        found.clear();
        index.clear();
        builtAt = -refreshTicks;
    }

    private void build(Intel intel, boolean recon){
        seen.clear();
        found.clear();
        index.clear();
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo info = intel.turrets.get(i);
            if(recon && !info.seen) continue;
            Building turret = world.build(info.pos);
            if(turret == null || turret.team == intel.team || !(turret.block instanceof BaseTurret)) continue;
            if(needsItems(turret.block)) around(turret, null, turret, items);
            if(needsLiquid(turret.block)) around(turret, null, turret, liquids);
        }
        //очередь растёт на ходу: ближние к турелям обходятся раньше дальних
        for(int i = 0; i < seen.size; i++){
            Feeder node = seen.get(i);
            if(node.depth >= maxDepth) continue;
            if(node.straight >= 0){
                Building behind = node.build.nearby(node.straight);
                if(behind != null) consider(node.build, behind, node, node.turret, node.kind);
            }else{
                around(node.build, node, node.turret, node.kind);
            }
        }
        //кормит ли участок кого-то, решают те, кто дальше него: соседний разветвитель, получающий из
        //него же, за подвоз не считается
        for(int i = seen.size - 1; i >= 0; i--){
            Feeder node = seen.get(i);
            node.fed |= node.supplied || node.depth >= maxDepth;
            if(!node.fed) continue;
            for(int k = 0; k < node.downstream.size; k++){
                Feeder lower = seen.get(node.downstream.get(k));
                if(lower.depth < node.depth) lower.fed = true;
            }
        }
        for(int i = 0; i < seen.size; i++){
            if(seen.get(i).fed) found.add(seen.get(i));
        }
    }

    /** Кто может отдавать груз в to: соседи и, у мостов, дальние концы. */
    private void around(Building to, @Nullable Feeder node, Building turret, byte kind){
        for(int i = 0; i < to.proximity.size; i++){
            consider(to, to.proximity.get(i), node, turret, kind);
        }
        if(to instanceof ItemBridge.ItemBridgeBuild bridge){
            for(int i = 0; i < bridge.incoming.size; i++){
                Building from = world.build(bridge.incoming.get(i));
                if(from instanceof ItemBridge.ItemBridgeBuild sender && sender.team == to.team && sender.link == to.pos()){
                    link(from, node, turret, kind, -1);
                }
            }
        }
        if(to instanceof DirectionBridge.DirectionBridgeBuild bridge){
            for(DirectionBridge.DirectionBridgeBuild from : bridge.occupied){
                if(from != null && from.isValid() && from.team == to.team && from.findLink() == bridge){
                    link(from, node, turret, kind, -1);
                }
            }
        }
    }

    /** Сосед from: звено цепи, источник или никто. */
    private void consider(Building to, Building from, @Nullable Feeder node, Building turret, byte kind){
        if(from.team != to.team || from.block instanceof BaseTurret) return;
        if(!transport(from, kind)){
            if(node != null && source(from, to, kind) && accepts(to, from)) node.supplied = true;
            return;
        }
        if(from.block instanceof Junction || from.block instanceof DuctJunction || from.block instanceof LiquidJunction){
            Tile edge = Edges.getFacingEdge(to.tile, from.tile);
            int side = edge == null ? -1 : edge.relativeTo(from.tile.x, from.tile.y);
            if(side >= 0 && accepts(to, from)) link(from, node, turret, kind, side);
        }else if(pushes(from, to, kind) && accepts(to, from)){
            link(from, node, turret, kind, -1);
        }
    }

    private void link(Building from, @Nullable Feeder node, Building turret, byte kind, int straight){
        //у перекрёстка две независимые линии, каждая - своё звено
        int key = (from.tile.x + from.tile.y * world.width()) * 5 + straight + 1;
        int at = index.get(key, -1);
        if(at < 0){
            at = seen.size;
            index.put(key, at);
            seen.add(new Feeder(from, kind, straight, node == null ? 1 : node.depth + 1, node, turret));
        }
        if(node != null) seen.get(at).downstream.add(index.get(key(node), -1));
    }

    private static int key(Feeder node){
        return (node.build.tile.x + node.build.tile.y * world.width()) * 5 + node.straight + 1;
    }

    private static boolean transport(Building build, byte kind){
        Block block = build.block;
        if(kind == liquids){
            return block instanceof Conduit || block instanceof LiquidRouter || block instanceof LiquidJunction
                || block instanceof LiquidBridge || block instanceof DirectionLiquidBridge;
        }
        return block instanceof Conveyor || block instanceof Duct || block instanceof StackConveyor
            || block instanceof Router || block instanceof DuctRouter || block instanceof OverflowDuct
            || block instanceof Sorter || block instanceof OverflowGate
            || block instanceof Junction || block instanceof DuctJunction
            || (block instanceof ItemBridge && !(block instanceof LiquidBridge))
            || (block instanceof DirectionBridge && !(block instanceof DirectionLiquidBridge));
    }

    /** Отдаёт ли from сам что-то такое, чего раньше в цепи не было. */
    private static boolean source(Building from, Building to, byte kind){
        if(from.block instanceof DirectionalUnloader) return kind == items && from.front() == to;
        return kind == items ? from.block.outputsItems() : from.block.outputsLiquid && from.block.hasLiquids;
    }

    /** Отдаёт ли звено from груз прямо в соседа to. */
    private static boolean pushes(Building from, Building to, byte kind){
        Block block = from.block;
        if(block instanceof StackConveyor stack){
            //пластаниевый в конце линии раздаёт во все стороны, кроме обратной
            if(from.front() != null && from.front().block instanceof StackConveyor) return from.front() == to;
            return stack.outputRouter ? side(from, to) != (from.rotation + 2) % 4 : from.front() == to;
        }
        if(block instanceof Conveyor || block instanceof Duct || block instanceof Conduit) return from.front() == to;
        if(block instanceof DuctRouter || block instanceof OverflowDuct){
            return side(from, to) != (from.rotation + 2) % 4;
        }
        if(from instanceof ItemBridge.ItemBridgeBuild bridge){
            //наружу раздаёт только принимающий конец, и не туда, откуда ему шлют
            if(((ItemBridge)block).linkValid(from.tile, world.tile(bridge.link)) || bridge.incoming.size == 0) return false;
            int out = side(from, to);
            for(int i = 0; i < bridge.incoming.size; i++){
                Tile sender = world.tile(bridge.incoming.get(i));
                if(sender != null && from.tile.absoluteRelativeTo(sender.x, sender.y) == out) return false;
            }
            return true;
        }
        if(from instanceof DirectionBridge.DirectionBridgeBuild bridge){
            if(bridge.findLink() != null || from.front() != to) return false;
            for(DirectionBridge.DirectionBridgeBuild other : bridge.occupied){
                if(other != null && other.isValid()) return true;
            }
            return false;
        }
        //разветвители, сортировщики, баки отдают во все стороны
        return true;
    }

    /** Возьмёт ли to груз от соседа from. */
    private static boolean accepts(Building to, Building from){
        Block block = to.block;
        if(block instanceof BaseTurret) return true;
        if(block instanceof StackConveyor){
            return from.block instanceof StackConveyor ? from.front() == to : to.front() != from;
        }
        if(block instanceof ArmoredConveyor){
            return to.front() != from && (from.block instanceof Conveyor || fromBack(to, from));
        }
        if(block instanceof Conveyor) return to.front() != from;
        if(block instanceof Duct duct){
            if(!duct.armored) return to.front() != from;
            return (from.block.rotate && from.front() == to && from.block.isDuct) || fromBack(to, from);
        }
        if(block instanceof DuctRouter || block instanceof OverflowDuct) return fromBack(to, from);
        if(to instanceof DirectionBridge.DirectionBridgeBuild bridge){
            return bridge.findLink() != null && to.front() != from;
        }
        if(to instanceof ItemBridge.ItemBridgeBuild bridge){
            //непривязанный конец берёт только с дальнего моста, привязанный - отовсюду, кроме стороны связи
            Tile other = world.tile(bridge.link);
            return ((ItemBridge)block).linkValid(to.tile, other)
                && to.tile.absoluteRelativeTo(other.x, other.y) != side(to, from);
        }
        if(block instanceof ArmoredConduit){
            return to.front() != from && (from.block instanceof Conduit || from.block instanceof DirectionLiquidBridge
                || from.block instanceof LiquidJunction || fromBack(to, from));
        }
        if(block instanceof Conduit) return to.front() != from;
        return true;
    }

    /** В какую сторону от однотайлового from стоит сосед to. */
    private static int side(Building from, Building to){
        Tile edge = Edges.getFacingEdge(to.tile, from.tile);
        return edge == null ? -1 : from.tile.absoluteRelativeTo(edge.x, edge.y);
    }

    /** Подаёт ли from в to сзади. */
    private static boolean fromBack(Building to, Building from){
        Tile edge = Edges.getFacingEdge(from.tile, to.tile);
        return edge != null && edge.relativeTo(to.tile.x, to.tile.y) == to.rotation;
    }

    private static boolean needsItems(Block block){
        if(block instanceof ItemTurret) return true;
        for(Consume consume : block.nonOptionalConsumers){
            if(consume instanceof ConsumeItems || consume instanceof ConsumeItemFilter
                || consume instanceof ConsumeItemDynamic) return true;
        }
        return false;
    }

    /** Охлаждение не в счёт: без него турель стреляет, только медленнее. */
    private static boolean needsLiquid(Block block){
        if(block instanceof LiquidTurret || block instanceof ContinuousLiquidTurret) return true;
        for(Consume consume : block.nonOptionalConsumers){
            if(consume instanceof ConsumeLiquidBase || consume instanceof ConsumeLiquids
                || consume instanceof ConsumeLiquidsDynamic) return true;
        }
        return false;
    }
}
