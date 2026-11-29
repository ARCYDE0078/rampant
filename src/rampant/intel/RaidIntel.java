package rampant.intel;

import arc.struct.*;
import mindustry.game.*;
import mindustry.game.Teams.*;
import mindustry.gen.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.power.*;
import mindustry.world.blocks.production.*;
import mindustry.world.blocks.units.*;
import rampant.logic.*;
import rampant.path.*;

import static mindustry.Vars.*;

/**
 * Что у противника стоит громить налётом: опустевшие турели, питание обороны, подвоз боеприпасов и самое
 * шумное производство. Часы у разведки свои: они идут на столько тиков, сколько ей сообщили при обходе.
 */
public final class RaidIntel{
    /** Почему постройка попала в цели. */
    public enum Kind{ emptyTurret, power, supply, noise }

    public static final class Mark{
        public int pos, block;
        public float x, y, value;
        public Kind kind;
    }

    /** Лучшее найденное скопление. */
    public static final class Cluster{
        /** Клетка крупной сетки в середине окна, середина тяжести целей в мировых единицах, вес и оценка. */
        public int cell;
        public float x, y, value, score;
    }

    private final Intel intel;
    public final Seq<Mark> marks = new Seq<>(false);
    private final Seq<Mark> pool = new Seq<>(false);

    private float clock;
    /** С какого момента турель не может стрелять: позиция -> показание часов. Второй набор - на замену. */
    private IntFloatMap empty = new IntFloatMap(), emptyNext = new IntFloatMap();
    /** Чем турель стреляла в последний раз: опустевшая сама об этом уже не скажет. Позиция -> id предмета. */
    private final IntIntMap lastAmmo = new IntIntMap();
    /** Предметы, которыми стреляют турели, и сети, которые их питают. */
    private final IntSet ammo = new IntSet(), defense = new IntSet();
    /** Сглаженная доля времени работы каждой производящей постройки. */
    private IntFloatMap activity = new IntFloatMap(), activityNext = new IntFloatMap();
    /** Когда цели собирались в прошлый раз; меньше 0 - ещё ни разу. */
    private float updatedAt = -1f;
    private final float[] forget;
    /** То же, что grid.prey, но только питание и подвоз боеприпасов: по этому выбирают прицельный десант. */
    private final float[] stock;
    private final Seq<Mark> found = new Seq<>();
    /** Середины, вокруг которых веса набралось на налёт. Считаются раз за сбор целей: отряды спрашивают часто. */
    private final IntSeq centers = new IntSeq();
    private final IntSet listed = new IntSet();
    private final Seq<Building> connected = new Seq<>();

    RaidIntel(Intel intel){
        this.intel = intel;
        forget = new float[intel.grid.length];
        stock = new float[intel.grid.length];
    }

    /**
     * Следит за турелями сразу после их обхода: какие не могут стрелять и чем стреляют остальные.
     * Это дёшево, поэтому делается всегда: когда тактика откроется, данные уже будут.
     */
    void watchTurrets(boolean recon, float ticks){
        clock += ticks;
        emptyNext.clear();
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo info = intel.turrets.get(i);
            if(recon && !info.seen) continue;
            if(info.starving){
                emptyNext.put(info.pos, empty.get(info.pos, clock));
            }else if(world.build(info.pos) instanceof ItemTurret.ItemTurretBuild turret && turret.ammo.size > 0){
                lastAmmo.put(info.pos, ((ItemTurret.ItemEntry)turret.ammo.peek()).item.id);
            }
        }
        IntFloatMap swap = empty;
        empty = emptyNext;
        emptyNext = swap;
    }

    /** Не могла стрелять уже при прошлом обходе. */
    public boolean starving(int pos){
        return empty.containsKey(pos);
    }

    /** Не может стрелять достаточно долго, чтобы считать это дырой в обороне, а не заминкой подвоза. */
    public boolean emptied(int pos){
        return empty.containsKey(pos) && clock - empty.get(pos, clock) >= RaidRules.emptyTicks;
    }

    /**
     * Пути обычно помнят турель, у которой кончились патроны, ещё секунд пятнадцать. Про явно опустевшую
     * помнить незачем: там, где она была, дороги сразу считаются по нынешнему огню.
     */
    public void forgetEmpty(boolean recon){
        boolean any = false;
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo info = intel.turrets.get(i);
            if((recon && !info.seen) || !emptied(info.pos)) continue;
            if(!any){
                IntelGrid.clear(forget);
                any = true;
            }
            intel.grid.addDisc(forget, info.x, info.y, info.range + Intel.rangeMargin, 0f, 1f);
            intel.fire.settle(info.pos, info.dpsGround);
        }
        if(!any) return;
        IntelGrid.settle(intel.grid.routeGround, intel.grid.ground, forget);
        IntelGrid.settle(intel.grid.routeAir, intel.grid.air, forget);
    }

    /** Заново собирает цели. */
    public void update(boolean recon){
        boolean first = updatedAt < 0f;
        float ticks = first ? 0f : clock - updatedAt;
        updatedAt = clock;

        pool.addAll(marks);
        marks.clear();
        IntelGrid.clear(intel.grid.prey);
        IntelGrid.clear(stock);
        ammo.clear();
        defense.clear();

        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo info = intel.turrets.get(i);
            if(recon && !info.seen) continue;
            Building build = world.build(info.pos);
            if(build == null) continue;

            int item = lastAmmo.get(info.pos, -1);
            if(item >= 0) ammo.add(item);
            if(build.power != null && build.block.consumesPower) defense.add(build.power.graph.getID());
            if(emptied(info.pos)) mark(build, RaidRules.emptyTurret, Kind.emptyTurret);
        }

        activityNext.clear();
        Seq<TeamData> present = state.teams.present;
        for(int i = 0; i < present.size; i++){
            TeamData data = present.get(i);
            if(data.team == intel.team || data.team == Team.derelict) continue;

            Seq<Building> buildings = data.buildings;
            for(int j = 0; j < buildings.size; j++){
                consider(buildings.get(j), first, ticks);
            }
        }
        IntFloatMap swap = activity;
        activity = activityNext;
        activityNext = swap;
        listCenters();
    }

    private void listCenters(){
        IntelGrid grid = intel.grid;
        centers.clear();
        listed.clear();
        for(int i = 0; i < marks.size; i++){
            int own = grid.index(marks.get(i).x, marks.get(i).y);
            //серединой может быть и соседняя пустая клетка: так два скопления по краям не теряются
            int ox = own % grid.width, oy = own / grid.width;
            for(int cy = Math.max(0, oy - 1); cy <= Math.min(grid.height - 1, oy + 1); cy++){
                for(int cx = Math.max(0, ox - 1); cx <= Math.min(grid.width - 1, ox + 1); cx++){
                    int cell = cx + cy * grid.width;
                    if(listed.add(cell) && grid.around(grid.prey, cx, cy) >= RaidRules.minValue) centers.add(cell);
                }
            }
        }
    }

    private void consider(Building build, boolean first, float ticks){
        boolean fed = build.power != null && defense.contains(build.power.graph.getID());

        if(build instanceof PowerGenerator.GeneratorBuild generator){
            float output = ((PowerGenerator)build.block).powerProduction * 60f;
            mark(build, RaidRules.generator(output, fed, generator.productionEfficiency > 0f), Kind.power);
        }else if(build.block instanceof PowerNode || build.block instanceof BeamNode){
            float value = RaidRules.powerNode(fed && build.power.links.size >= RaidRules.nodeLinks, supported(build));
            if(value > 0f) mark(build, value, Kind.power);
        }else if(build.block instanceof Battery){
            if(fed) mark(build, RaidRules.battery, Kind.power);
        }else if(build instanceof Drill.DrillBuild drill){
            boolean supplies = drill.dominantItem != null && ammo.contains(drill.dominantItem.id);
            producer(build, supplies ? RaidRules.ammoDrill : 0f, RaidRules.drillNoise,
                build.efficiency > 0f && drill.lastDrillSpeed > 0f, first, ticks);
        }else if(build instanceof BeamDrill.BeamDrillBuild drill){
            boolean supplies = drill.lastItem != null && ammo.contains(drill.lastItem.id);
            producer(build, supplies ? RaidRules.ammoDrill : 0f, RaidRules.drillNoise,
                build.efficiency > 0f && drill.lastDrillSpeed > 0f, first, ticks);
        }else if(build instanceof GenericCrafter.GenericCrafterBuild){
            producer(build, suppliesAmmo((GenericCrafter)build.block) ? RaidRules.ammoFactory : 0f,
                RaidRules.factoryNoise, build.efficiency > 0f, first, ticks);
        }else if(build.block instanceof UnitBlock || build.block instanceof UnitAssembler){
            producer(build, 0f, RaidRules.unitNoise, build.efficiency > 0f, first, ticks);
        }
    }

    /** Сколько блоков поддержки подключено прямо к узлу и получает от него энергию. */
    private int supported(Building node){
        int count = 0;
        node.getPowerConnections(connected);
        for(int i = 0; i < connected.size; i++){
            Building other = connected.get(i);
            //в мёртвой сети блок и так не работает - рвать там нечего
            if(support(other.block) && other.block.consPower != null && other.power.status > 0.01f) count++;
        }
        connected.clear();
        return count;
    }

    /** То, что чинит, ускоряет или прикрывает щитом оборону. */
    private static boolean support(Block block){
        return block instanceof MendProjector || block instanceof RegenProjector || block instanceof OverdriveProjector
            || block instanceof ForceProjector || block instanceof BaseShield || block instanceof ShockwaveTower
            || block instanceof BuildTurret || block instanceof RepairTurret || block instanceof RepairTower;
    }

    private boolean suppliesAmmo(GenericCrafter block){
        if(block.outputItems == null) return false;
        for(int i = 0; i < block.outputItems.length; i++){
            if(ammo.contains(block.outputItems[i].item.id)) return true;
        }
        return false;
    }

    /** @param role вес за место в снабжении обороны; @param noise вес за шум, пока работает */
    private void producer(Building build, float role, float noise, boolean working, boolean first, float ticks){
        int pos = build.pos();
        //в первый раз прошлого нет: берём то, что видно сейчас, иначе враг полминуты не слышал бы ничего
        float heard = first ? (working ? 1f : 0f) : RaidRules.activity(activity.get(pos, 0f), working, ticks);
        activityNext.put(pos, heard);
        float value = role + noise * heard;
        if(value >= 0.5f) mark(build, value, role > 0f ? Kind.supply : Kind.noise);
    }

    private void mark(Building build, float value, Kind kind){
        Mark mark = pool.size > 0 ? pool.pop() : new Mark();
        mark.pos = build.pos();
        mark.block = build.block.id;
        mark.x = build.x;
        mark.y = build.y;
        mark.value = value;
        mark.kind = kind;
        marks.add(mark);
        int cell = intel.grid.index(build.x, build.y);
        intel.grid.prey[cell] += value;
        if(stocks(kind)) stock[cell] += value;
    }

    /** Питание обороны или подвоз боеприпасов - то, ради чего стоит везти десант за оборону. */
    private static boolean stocks(Kind kind){
        return kind == Kind.power || kind == Kind.supply;
    }

    /** Цела ли ещё цель и всё ли ещё она цель: опустевшая турель, получившая патроны, больше не дыра. */
    public boolean stands(int pos, int block, Kind kind){
        Building build = world.build(pos);
        if(build == null || build.pos() != pos || build.block.id != block
            || build.team == intel.team || build.team == Team.derelict) return false;
        return kind != Kind.emptyTurret || starving(pos);
    }

    /**
     * Самое заманчивое скопление для отряда, или null, если ничего достойного нет.
     *
     * @param air отряд летит - огонь берётся по воздушным целям
     * @param rejected клетки, до которых недавно не вышло добраться: номер клетки -> с какого момента снова можно
     */
    public @arc.util.Nullable Cluster best(boolean air, int toughness, float fromX, float fromY,
                                           IntFloatMap rejected, float now){
        return choose(false, air, toughness, fromX, fromY, rejected, now);
    }

    /**
     * То же для прицельного десанта: считаются только питание и подвоз боеприпасов, а огонь - по
     * воздушным целям, потому что туда летят.
     */
    public @arc.util.Nullable Cluster bestStock(int toughness, float fromX, float fromY,
                                                IntFloatMap rejected, float now){
        return choose(true, true, toughness, fromX, fromY, rejected, now);
    }

    private Cluster choose(boolean stockOnly, boolean air, int toughness, float fromX, float fromY,
                           IntFloatMap rejected, float now){
        IntelGrid grid = intel.grid;
        float[] fire = air ? grid.air : grid.ground, prey = stockOnly ? stock : grid.prey;
        Cluster best = null;
        for(int i = 0; i < centers.size; i++){
            int cell = centers.get(i);
            if(rejected.get(cell, 0f) > now) continue;
            int cx = cell % grid.width, cy = cell / grid.width;
            float value = grid.around(prey, cx, cy);
            float dx = IntelGrid.center(cx) - fromX, dy = IntelGrid.center(cy) - fromY;
            float score = RaidRules.score(value, ThreatCost.share(grid.maxAround(fire, cx, cy), toughness),
                grid.maxAround(grid.deaths, cx, cy), (float)Math.sqrt(dx * dx + dy * dy));
            if(score < RaidRules.minScore) continue;
            //равные оценки: берём ту середину, где самой цели больше
            if(best == null || score > best.score + 0.001f
                || (score > best.score - 0.001f && prey[cell] > prey[best.cell])){
                if(best == null) best = new Cluster();
                best.cell = cell;
                best.value = value;
                best.score = score;
            }
        }
        if(best != null) weigh(best, stockOnly);
        return best;
    }

    /** Отвергает середину скопления вместе с соседними: иначе их перебирали бы по очереди. */
    public void shun(IntFloatMap rejected, int cell, float until){
        int width = intel.grid.width, cx = cell % width, cy = cell / width, spread = RaidRules.shunCells;
        for(int y = Math.max(0, cy - spread); y <= Math.min(intel.grid.height - 1, cy + spread); y++){
            for(int x = Math.max(0, cx - spread); x <= Math.min(width - 1, cx + spread); x++){
                int near = x + y * width;
                rejected.put(near, Math.max(rejected.get(near, 0f), until));
            }
        }
    }

    private boolean inWindow(Mark mark, int cell){
        int width = intel.grid.width, own = intel.grid.index(mark.x, mark.y);
        return Math.abs(own % width - cell % width) <= 1 && Math.abs(own / width - cell / width) <= 1;
    }

    /** Середина тяжести того, что набрало вес: центр самого окна бывает сдвинут в сторону отряда. */
    private void weigh(Cluster cluster, boolean stockOnly){
        float x = 0f, y = 0f, total = 0f;
        for(int i = 0; i < marks.size; i++){
            Mark mark = marks.get(i);
            if(!inWindow(mark, cluster.cell) || (stockOnly && !stocks(mark.kind))) continue;
            x += mark.x * mark.value;
            y += mark.y * mark.value;
            total += mark.value;
        }
        cluster.x = x / total;
        cluster.y = y / total;
    }

    /** Цели скопления, самые весомые первыми. */
    public Seq<Mark> targets(Cluster cluster){
        return gather(cluster, false);
    }

    /** Цели десанта: из скопления берутся только питание и подвоз боеприпасов. */
    public Seq<Mark> stockTargets(Cluster cluster){
        return gather(cluster, true);
    }

    private Seq<Mark> gather(Cluster cluster, boolean stockOnly){
        found.clear();
        float reach2 = RaidRules.targetRadius * RaidRules.targetRadius;
        for(int i = 0; i < marks.size; i++){
            Mark mark = marks.get(i);
            if(stockOnly && !stocks(mark.kind)) continue;
            float dx = mark.x - cluster.x, dy = mark.y - cluster.y;
            if(dx * dx + dy * dy <= reach2 || inWindow(mark, cluster.cell)) found.add(mark);
        }
        found.sort((a, b) -> a.value != b.value ? Float.compare(b.value, a.value) : Integer.compare(a.pos, b.pos));
        if(found.size > RaidRules.maxTargets) found.truncate(RaidRules.maxTargets);
        return found;
    }
}
