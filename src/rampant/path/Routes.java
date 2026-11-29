package rampant.path;

import arc.struct.*;
import arc.util.*;
import mindustry.ai.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.meta.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.util.*;

import java.util.*;
import java.util.concurrent.*;

import static mindustry.Vars.*;

/**
 * Маршруты врага. ИИ юнита спрашивает поле, а здесь оно раз в пару секунд пересчитывается: в игровом
 * потоке снимается копия клеток, угрозы и целей, сама прокладка идёт в отдельном потоке.
 */
public class Routes{
    /** Как часто пересчитывать, в тиках. */
    public static final float refreshTicks = 120f;
    /** Поле, которое никто не спрашивал столько тиков, выбрасывается. */
    private static final float forgetTicks = 600f;
    /**
     * Во сколько раз огонь у самой цели важнее огня по дороге к ней: воздух выбирает слабо защищённые
     * цели и готов ради этого лететь дальше.
     */
    public static final int exposureWeight = 4;
    private static final int maxStarts = 256;
    /** С такой игровой цены клетка корабля - суша или своя стена. */
    private static final int navalLand = 6000;

    /** Юнит, который ходит по нашим маршрутам: с его места тоже прокладывается дорога. */
    public interface Routed{
        /** Поле, по которому юнит шёл на последнем ходу, или null. */
        Slot routeSlot();
    }

    /** Поправка к штрафам за огонь по крупным клеткам перед прокладкой наземных дорог. */
    public interface PenaltyHook{
        void adjust(Team team, int[] penalty, int width, int height);
    }

    /** Один вид маршрутов: для кого и куда. */
    public static class Slot{
        public final Team team;
        public final boolean air;
        /** Тип проходимости игры (только для земли). */
        public final int costType;
        public final int toughness;
        /** Для тех, кто сам ломает постройки: вражеские стены на этой дороге дешевле, чем у игры. */
        private boolean breaker;
        /** К каким постройкам летим (только для воздуха). */
        public final BlockFlag goal;

        private String key;
        /** Последнее готовое поле; пишется потоком расчёта. */
        private volatile RouteField field;
        private float lastUsed;
        private boolean submitted;

        //с какими данными считали в прошлый раз - чтобы не пересчитывать одно и то же
        private int[] penalty, sources, sourceDist, goals, spots, relief;
        private FireDiscs fire;
        private int tilesVersion = -1;
        private final IntSeq starts = new IntSeq();
        private TargetProbe probe;
        /** Добавочная цена по крупным клеткам: только у дорог в обход, иначе null. */
        private int[] extra;
        /**
         * Клетка, откуда оценивали обход: заменяет ему точки появления. Без неё линия обхода на карте не
         * появилась бы: при первом расчёте по этому полю ещё никто не идёт, а из-за юнитов поле не пересчитывают.
         */
        private int from = -1;
        /**
         * Позиции построек, к которым ведёт дорога налёта, иначе null. Это живой список плана: цели
         * из него пропадают по мере разгрома.
         */
        private IntSeq targets;

        public boolean breaker(){
            return breaker;
        }

        /** Дорога в обход главной - для клещей. */
        public boolean flank(){
            return extra != null;
        }

        /** Дорога к целям налёта. */
        public boolean raid(){
            return targets != null;
        }

        /** Ведут ли оба поля к целям одного и того же налёта (скажем, для разной живучести). */
        public boolean sameRaid(Slot other){
            return targets != null && targets == other.targets;
        }

        Slot(Team team, boolean air, int costType, int toughness, BlockFlag goal){
            this.team = team;
            this.air = air;
            this.costType = costType;
            this.toughness = toughness;
            this.goal = goal;
        }

        /** Готовое поле или null, пока оно ещё не посчитано. */
        public RouteField field(){
            return field;
        }
    }

    /** Берёт цели так же, как это делает игра для своего поля пути к ядрам. */
    private static final class TargetProbe extends Pathfinder.EnemyCoreField{
        IntSeq positions(Team team, IntSeq out){
            this.team = team;
            out.clear();
            getPositions(out);
            return out;
        }
    }

    private static final class Task{
        Slot slot;
        RouteBuilder.Input input;
        RouteField previous;
        /** Для земли: копия клеток игры, из которой в потоке расчёта получаются стоимости. */
        int[] tiles;
        int teamId;
    }

    private final ObjectMap<String, Slot> slots = new ObjectMap<>();
    private final Seq<Slot> list = new Seq<>();
    private final RouteBuilder builder = new RouteBuilder();
    private final IntSeq tmpTargets = new IntSeq();
    private final Perf perf;

    /** Разведанные мины; пока тактика закрыта, список пуст. */
    public @Nullable Mines mines;

    /** Дорожает ли дорога там, где недавно полегло много своих, см. {@link MemoryRules}. */
    public boolean memory;

    private Executor executor;
    private PenaltyHook penaltyHook;
    private volatile boolean busy;
    private volatile long solveNanos = -1L;

    /** Две копии клеток: текущая (её может читать поток расчёта) и черновик для сравнения. */
    private int[] tiles, spare;
    private int tilesVersion;
    private float now, nextCycle;

    public Routes(Perf perf){
        this.perf = perf;
    }

    /** Для тестов: считать прямо в вызывающем потоке. null - вернуть обычный фоновый поток. */
    public void setExecutor(Executor executor){
        this.executor = executor;
    }

    public void setPenaltyHook(PenaltyHook hook){
        penaltyHook = hook;
    }

    private Executor executor(){
        if(executor == null){
            executor = Executors.newSingleThreadExecutor(r -> {
                Thread thread = new Thread(r, "rampant-paths");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            });
        }
        return executor;
    }

    /** Новая карта: все поля забываются. Идущий расчёт спокойно доживает свой век. */
    public void reset(){
        slots.clear();
        list.clear();
        tiles = spare = null;
        tilesVersion = 0;
        solveNanos = -1L;
        now = nextCycle = 0f;
    }

    /** @param breaker ломает ли постройки сам тот, кто пойдёт по дороге */
    public Slot ground(Team team, int costType, int toughness, boolean breaker){
        String key = "g" + team.id + ":" + costType + ":" + toughness + (breaker ? "b" : "");
        Slot slot = slots.get(key);
        if(slot == null){
            slot = add(key, new Slot(team, false, costType, toughness, null));
            slot.breaker = breaker;
        }
        slot.lastUsed = now;
        return slot;
    }

    public Slot air(Team team, BlockFlag goal, int toughness){
        String key = "a" + team.id + ":" + goal.ordinal() + ":" + toughness;
        Slot slot = slots.get(key);
        if(slot == null) slot = add(key, new Slot(team, true, 0, toughness, goal));
        slot.lastUsed = now;
        return slot;
    }

    /**
     * Наземная дорога в обход: как обычная, но с добавочной ценой по крупным клеткам. Метка разделяет
     * разные обходы - под одной меткой добавка не меняется.
     */
    public Slot flank(Team team, int costType, int toughness, boolean breaker, int tag, int[] extra, int from){
        String key = "f" + team.id + ":" + costType + ":" + toughness + (breaker ? "b" : "") + ":" + tag;
        Slot slot = slots.get(key);
        if(slot == null){
            slot = new Slot(team, false, costType, toughness, null);
            slot.breaker = breaker;
            slot.extra = extra;
            slot.from = from;
            add(key, slot);
        }
        slot.lastUsed = now;
        return slot;
    }

    /**
     * Дорога налёта: ведёт не к ядрам и не к постройкам одного рода, а к перечисленным постройкам.
     *
     * @param tag разделяет разные налёты
     * @param from клетка, откуда оценивают дорогу: поля карты для земли, крупной сетки для воздуха
     */
    public Slot raid(Team team, boolean air, int costType, int toughness, boolean breaker, int tag, IntSeq targets,
        int from){
        //в воздухе стен нет
        if(air) breaker = false;
        String key = "r" + team.id + ":" + (air ? "a" : String.valueOf(costType)) + ":" + toughness
            + (breaker ? "b" : "") + ":" + tag;
        Slot slot = slots.get(key);
        if(slot == null){
            slot = new Slot(team, air, air ? 0 : costType, toughness, null);
            slot.breaker = breaker;
            slot.targets = targets;
            slot.from = from;
            add(key, slot);
        }
        slot.lastUsed = now;
        return slot;
    }

    /**
     * Прочность вражеской постройки на клетке, которую можно проломить: за неё цена наша, а не игровая.
     * 0 - такой на клетке нет, или этот способ ходьбы стен не считает.
     *
     * @param gameCost игровая цена клетки
     */
    private static int wallHealth(int costType, int teamId, int tile, int gameCost){
        if(gameCost < 0) return 0;
        if(costType == Pathfinder.costNaval){
            if(gameCost >= navalLand) return 0;
        }else if(costType != Pathfinder.costGround && costType != Pathfinder.costHover){
            return 0;
        }
        int team = PathTile.team(tile);
        return team != 0 && team != teamId ? PathTile.health(tile) : 0;
    }

    /**
     * Во что обходится наземная дорога без всяких добавок: клетки по меркам игры (стены - как для
     * пробивающего их) плюс огонь. Так честно сравнивать главную дорогу и обход: их собственные цены
     * посчитаны по-разному. Зовётся из игрового потока; клеток в дороге немного.
     */
    public long plainCost(Intel intel, int costType, int toughness, int[] path, int count){
        Pathfinder.PathCost cost = Pathfinder.costTypes.get(costType);
        FireDiscs fire = intel.groundFire();
        int width = world.width();
        long sum = 0;
        for(int i = 0; i < count; i++){
            int x = path[i] % width, y = path[i] / width;
            int tile = pathfinder.get(x, y);
            int base = cost.getCost(intel.team.id, tile);
            if(base < 0) continue;
            int under = ThreatCost.penalty(fire.at(x * tilesize, y * tilesize), toughness, ThreatCost.groundMax);
            int wall = wallHealth(costType, intel.team.id, tile, base);
            if(wall > 0){
                base = ThreatCost.wallCost(base, wall, toughness);
                under *= 1 + ThreatCost.wallDelay(wall, toughness);
            }
            sum += (long)base * ThreatCost.scale + under;
            if(mines != null && Mines.matters(costType) && mines.knows(intel.team, path[i])){
                sum += ThreatCost.minePenalty(toughness);
            }
        }
        return sum;
    }

    private Slot add(String key, Slot slot){
        slot.key = key;
        slots.put(key, slot);
        list.add(slot);
        return slot;
    }

    /** Все живые поля - для показа на экране и тестов. */
    public Seq<Slot> slots(){
        return list;
    }

    /** Годится ли постройка в цели: то же условие, что у летающего ИИ игры. */
    public static boolean activeTarget(Building b){
        return ((b.items != null && b.items.any()) || b.status() != BlockStatus.noInput) && b.block.targetable;
    }

    /** Раз в тик из общего цикла мода. */
    public void update(float delta, Seq<Intel> intels){
        now += delta;

        long done = solveNanos;
        if(!busy && done >= 0L){
            perf.solve.add(done);
            solveNanos = -1L;
        }
        if(busy) return;

        //только что заказанное поле считаем сразу, не дожидаясь очередного круга
        if(now < nextCycle && !newSlotReady(intels)) return;
        //если расчёт долгий (огромная карта, слабое устройство), пересчитываем реже
        float slow = perf.solve.last * 0.06f * 3f;
        nextCycle = now + Math.max(refreshTicks, slow);

        for(int i = list.size - 1; i >= 0; i--){
            Slot slot = list.get(i);
            if(now - slot.lastUsed > forgetTicks){
                list.remove(i);
                slots.remove(slot.key);
            }
        }
        if(list.isEmpty()) return;

        long start = Time.nanos();
        Seq<Task> tasks = prepare(intels);
        perf.snapshot.add(Time.timeSinceNanos(start));
        if(tasks.isEmpty()) return;

        busy = true;
        executor().execute(() -> run(tasks));
    }

    /**
     * Есть ли ещё ни разу не считанное поле, для которого всё готово. Разведка по команде заводится
     * не в тот же тик, что появляется её первый юнит: пока её нет, ждём, а не откладываем на круг.
     */
    private boolean newSlotReady(Seq<Intel> intels){
        for(int i = 0; i < list.size; i++){
            Slot slot = list.get(i);
            if(!slot.submitted && intelOf(intels, slot.team) != null) return true;
        }
        return false;
    }

    private static Intel intelOf(Seq<Intel> intels, Team team){
        for(int i = 0; i < intels.size; i++){
            if(intels.get(i).team == team) return intels.get(i);
        }
        return null;
    }

    private void run(Seq<Task> tasks){
        long start = Time.nanos();
        try{
            //черновики на все поля сразу: следующее переписывает их, только когда прежнее уже построено
            int[] base = null, walls = null;
            for(int i = 0; i < tasks.size; i++){
                Task task = tasks.get(i);
                if(task.tiles != null){
                    int length = task.tiles.length;
                    if(base == null || base.length != length) base = new int[length];
                    int costType = task.slot.costType, toughness = task.slot.toughness;
                    Pathfinder.PathCost cost = Pathfinder.costTypes.get(costType);
                    boolean breaks = task.slot.breaker;
                    if(breaks && (walls == null || walls.length != length)) walls = new int[length];
                    for(int t = 0; t < length; t++){
                        int value = cost.getCost(task.teamId, task.tiles[t]);
                        if(breaks){
                            int wall = wallHealth(costType, task.teamId, task.tiles[t], value);
                            walls[t] = wall > 0 ? ThreatCost.wallDelay(wall, toughness) : 0;
                            if(wall > 0) value = ThreatCost.wallCost(value, wall, toughness);
                        }
                        base[t] = value;
                    }
                    task.input.base = base;
                    task.input.walls = breaks ? walls : null;
                }
                //каждое поле публикуется сразу, как готово: дешёвые воздушные идут первыми
                task.slot.field = builder.build(task.input, task.previous);
            }
        }catch(Throwable t){
            Log.err("[RAMPANT] route calculation failed", t);
        }finally{
            solveNanos = Time.timeSinceNanos(start);
            busy = false;
        }
    }

    private Seq<Task> prepare(Seq<Intel> intels){
        int width = world.width(), height = world.height();
        collectStarts(width, height);

        boolean needTiles = list.contains(s -> !s.air);
        if(needTiles) snapshotTiles(width, height);

        Seq<Task> tasks = new Seq<>();
        //сначала воздух: сетка крупная и считается быстро
        for(int pass = 0; pass < 2; pass++){
            for(int i = 0; i < list.size; i++){
                Slot slot = list.get(i);
                if(slot.air != (pass == 0)) continue;
                Intel intel = intelOf(intels, slot.team);
                if(intel == null) continue;
                Task task = slot.air ? prepareAir(slot, intel) : prepareGround(slot, intel, width, height);
                if(task != null) tasks.add(task);
            }
        }
        for(int i = 0; i < list.size; i++) list.get(i).starts.clear();
        return tasks;
    }

    /** С чьих мест прокладывать дороги: точки появления волн и сами юниты, идущие по этим полям. */
    private void collectStarts(int width, int height){
        for(int i = 0; i < list.size; i++){
            Slot slot = list.get(i);
            slot.starts.clear();
            //по обходам и дорогам налётов волны от точек появления не ходят - только назначенные отряды
            if(!slot.air && !slot.flank() && !slot.raid() && state.rules.waves && slot.team == state.rules.waveTeam){
                for(var spawn : spawner.getSpawns()) slot.starts.add(spawn.array());
            }
            if(slot.from >= 0 && slot.from < width * height) slot.starts.add(slot.from);
        }

        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            if(!(unit.controller() instanceof Routed routed)) continue;
            Slot slot = routed.routeSlot();
            if(slot == null || slot.starts.size >= maxStarts) continue;
            if(slot.air){
                //сетку берём из поля: она совпадает с сеткой разведки
                RouteField field = slot.field;
                if(field != null){
                    slot.starts.add(IntelGrid.cellOf(unit.x, field.width) + IntelGrid.cellOf(unit.y, field.height) * field.width);
                }
            }else{
                int tx = unit.tileX(), ty = unit.tileY();
                if(tx >= 0 && ty >= 0 && tx < width && ty < height) slot.starts.add(tx + ty * width);
            }
        }
    }

    private void snapshotTiles(int width, int height){
        int length = width * height;
        if(spare == null || spare.length != length) spare = new int[length];
        for(int y = 0; y < height; y++){
            for(int x = 0; x < width; x++) spare[x + y * width] = pathfinder.get(x, y);
        }
        if(tiles == null || !Arrays.equals(tiles, spare)){
            int[] old = tiles;
            tiles = spare;
            spare = old;
            tilesVersion++;
        }
    }

    private static int[] penalties(float[] threat, int toughness, float max){
        int[] result = new int[threat.length];
        for(int i = 0; i < threat.length; i++) result[i] = ThreatCost.penalty(threat[i], toughness, max);
        return result;
    }

    private Task prepareGround(Slot slot, Intel intel, int width, int height){
        int[] sources;
        if(slot.raid()){
            tmpTargets.clear();
            for(int i = 0; i < slot.targets.size; i++){
                Building build = world.build(slot.targets.get(i));
                if(build != null && build.team != slot.team) tmpTargets.add(build.tile.array());
            }
            sources = tmpTargets.toArray();
        }else{
            if(slot.probe == null) slot.probe = new TargetProbe();
            sources = slot.probe.positions(slot.team, tmpTargets).toArray();
        }
        //огонь турелей считается по каждому тайлу, а здесь, на крупной сетке, только то, что к нему добавляется
        FireDiscs fire = intel.groundFire();
        int[] penalty = new int[intel.grid.length];
        int[] relief = null;
        //раньше поправки: пролом должен манить и туда, где перед ним многие полегли
        if(memory) MemoryRules.add(penalty, intel.grid.deaths, MemoryRules.groundMax);
        if(penaltyHook != null){
            penaltyHook.adjust(slot.team, penalty, intel.grid.width, intel.grid.height);
            //та же поправка для огня по тайлам: смотрим, что она делает с целым
            relief = new int[penalty.length];
            Arrays.fill(relief, RouteBuilder.Input.whole);
            penaltyHook.adjust(slot.team, relief, intel.grid.width, intel.grid.height);
        }
        if(slot.extra != null && slot.extra.length == penalty.length){
            for(int i = 0; i < penalty.length; i++) penalty[i] += slot.extra[i];
        }

        int[] spots = mines != null && Mines.matters(slot.costType) ? mines.spots(slot.team) : null;

        if(slot.submitted && slot.tilesVersion == tilesVersion && Arrays.equals(slot.penalty, penalty)
            && Arrays.equals(slot.sources, sources) && Arrays.equals(slot.spots, spots)
            && Arrays.equals(slot.relief, relief) && fire.same(slot.fire)) return null;
        slot.submitted = true;
        slot.fire = fire;
        slot.relief = relief;
        slot.spots = spots;
        slot.tilesVersion = tilesVersion;
        slot.penalty = penalty;
        slot.sources = sources;

        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = width;
        in.height = height;
        //корабли по суше не ходят, но поле через неё строится - иначе от ядра на суше его не провести
        in.passLimit = slot.costType == Pathfinder.costNaval ? navalLand : 0;
        in.penalty = penalty;
        in.penaltyWidth = intel.grid.width;
        in.penaltyCell = IntelGrid.cellTiles;
        in.fire = fire;
        in.toughness = slot.toughness;
        in.fireMax = ThreatCost.groundMax;
        in.relief = relief;
        in.spots = spots;
        in.spotPenalty = ThreatCost.minePenalty(slot.toughness);
        in.sources = sources;
        in.sourceCount = sources.length;
        in.corridorRadius = RouteBuilder.groundCorridor;
        in.starts = slot.starts.toArray();
        in.startCount = in.starts.length;

        Task task = new Task();
        task.slot = slot;
        task.input = in;
        task.previous = slot.field;
        task.tiles = tiles;
        task.teamId = slot.team.id;
        return task;
    }

    private Task prepareAir(Slot slot, Intel intel){
        IntelGrid grid = intel.grid;
        int[] penalty = penalties(grid.routeAir, slot.toughness, ThreatCost.airMax);
        if(memory) MemoryRules.add(penalty, grid.deaths, MemoryRules.airMax);

        Seq<Building> buildings;
        if(slot.raid()){
            buildings = new Seq<>();
            for(int i = 0; i < slot.targets.size; i++){
                Building b = world.build(slot.targets.get(i));
                if(b != null && b.team != slot.team) buildings.add(b);
            }
        }else{
            buildings = indexer.getEnemy(slot.team, slot.goal);
        }
        IntSeq cells = new IntSeq(), dists = new IntSeq(), found = new IntSeq();
        boolean[] taken = new boolean[grid.length];
        for(int i = 0; i < buildings.size; i++){
            Building b = buildings.get(i);
            //ядро и цели налёта годятся всегда (опустевшая турель «не работает» - потому и цель),
            //остальные цели - как у игры: только работающие или с запасами
            if(!slot.raid() && slot.goal != BlockFlag.core && !activeTarget(b)) continue;
            int cell = grid.index(b.x, b.y);
            if(taken[cell]) continue;
            taken[cell] = true;
            cells.add(cell);
            dists.add(penalty[cell] * exposureWeight);
            found.add(b.pos());
        }

        int[] sources = cells.toArray(), sourceDist = dists.toArray(), goals = found.toArray();
        if(slot.submitted && Arrays.equals(slot.penalty, penalty) && Arrays.equals(slot.sources, sources)
            && Arrays.equals(slot.sourceDist, sourceDist) && Arrays.equals(slot.goals, goals)) return null;
        slot.submitted = true;
        slot.penalty = penalty;
        slot.sources = sources;
        slot.sourceDist = sourceDist;
        slot.goals = goals;

        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = grid.width;
        in.height = grid.height;
        in.penalty = penalty;
        in.penaltyWidth = grid.width;
        in.sources = sources;
        in.sourceCount = sources.length;
        in.sourceDist = sourceDist;
        in.goals = goals;
        in.diagonal = true;
        in.wantOwner = true;
        in.corridorRadius = RouteBuilder.airCorridor;
        in.starts = slot.starts.toArray();
        in.startCount = in.starts.length;

        Task task = new Task();
        task.slot = slot;
        task.input = in;
        task.previous = slot.field;
        return task;
    }
}
