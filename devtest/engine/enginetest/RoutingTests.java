package enginetest;

import arc.*;
import arc.files.*;
import arc.func.*;
import arc.math.*;
import arc.struct.*;
import arc.util.*;
import mindustry.ai.types.*;
import mindustry.content.*;
import mindustry.core.GameState.*;
import mindustry.entities.units.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.io.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.meta.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;
import rampant.path.*;

import static mindustry.Vars.*;

/** Этап 2: обход турелей по земле и в воздухе, подмена ИИ. */
public class RoutingTests{
    private final Rig rig;
    private final Brain brain;

    public RoutingTests(Rig rig){
        this.rig = rig;
        brain = rig.brain;
    }

    public void run(){
        Core.settings.put(Brain.setEnabled, true);
        Core.settings.put(Brain.setRecon, false);
        Core.settings.put(Experience.setDebugXp, -1);
        //в тестах маршруты считаются сразу, в том же потоке - результаты повторяемы
        brain.routes.setExecutor(Runnable::run);
        try{
            groundAvoidance();
            toughness();
            dryTurrets();
            otherGroundKinds();
            naval();
            airAvoidance();
            takeover();
            disabled();
            saveLoad();
            waves();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
        background();
        bigMap();
    }

    // --- приёмы ---

    private void unlock(float xp){
        state.rules.tags.put(Experience.tagXp, String.valueOf(xp));
    }

    private Building core(){
        Building core = world.build(10, 10);
        core.maxHealth = core.health = 1e9f;
        return core;
    }

    /** Юнит, которого турели не убьют: смотрим, где он ходит, а не выживет ли. Класс живучести берётся из типа. */
    private Unit spawn(UnitType type, Team team, int tx, int ty){
        Unit unit = type.spawn(team, tx * tilesize, ty * tilesize);
        unit.maxHealth = unit.health = 1e9f;
        return unit;
    }

    private static class Walk{
        float closest = Float.MAX_VALUE, toGoal = Float.MAX_VALUE;
        int ticks, routed;
        boolean arrived;

        @Override
        public String toString(){
            return "ближайший подход к турелям " + Mathf.round(closest) + ", до цели оставалось " + Mathf.round(toGoal)
                + ", тиков " + ticks + ", из них по маршруту " + routed;
        }
    }

    private static boolean routing(Unit unit){
        UnitController c = unit.controller();
        if(c instanceof RampantGroundAI g) return g.routing();
        if(c instanceof RampantSuicideAI s) return s.routing();
        if(c instanceof RampantFlyingAI f) return f.routing();
        return false;
    }

    /** Прокручивает игру, пока юнит не подойдёт к цели на arrive, и записывает, как близко он был к опасным точкам. */
    private Walk walk(Unit unit, Building goal, float arrive, int limit, Building... dangers){
        Walk result = new Walk();
        while(result.ticks < limit && unit.isAdded()){
            rig.step(1);
            result.ticks++;
            if(routing(unit)) result.routed++;
            //обычный путь игра считает в своём фоновом потоке; тесты крутят тики намного быстрее настоящей
            //игры, поэтому пока юнит идёт не по нашему маршруту, даём этому потоку немного настоящего времени
            else Threads.sleep(1);
            for(Building d : dangers) result.closest = Math.min(result.closest, unit.dst(d));
            float left = unit.dst(goal);
            result.toGoal = Math.min(result.toGoal, left);
            if(left <= arrive){
                result.arrived = true;
                break;
            }
        }
        return result;
    }

    /** Прямая дорога справа налево к ядру, а посередине неё - турели. */
    private Building[] corridorMap(int count, boolean loaded){
        rig.map(130, 70);
        Building[] turrets = new Building[count];
        for(int i = 0; i < count; i++){
            int x = 65 + i / 3 * 2, y = 8 + i % 3 * 2;
            turrets[i] = rig.place(Blocks.duo, x, y, Team.sharded);
            if(loaded) Rig.fill(turrets[i], Items.copper);
            turrets[i].maxHealth = turrets[i].health = 1e9f;
        }
        return turrets;
    }

    private void keepLoaded(Building[] turrets){
        for(Building t : turrets) Rig.fill(t, Items.copper);
    }

    private static String who(Unit unit){
        return unit.type.name + ":" + unit.controller().getClass().getSimpleName() + (unit.isAdded() ? "" : " (погиб)");
    }

    // --- наборы ---

    private void groundAvoidance(){
        Building[] turrets = corridorMap(6, true);
        Building core = core();
        unlock(0f);
        Unit control = spawn(UnitTypes.dagger, Team.crux, 118, 10);
        Walk plain = walk(control, core, 110f, 2500, turrets);
        rig.ok("без тактики враг идёт прямо под турели", plain.arrived && plain.closest < 60f && plain.routed == 0, plain);
        rig.ok("и ИИ у него обычный", control.controller().getClass() == GroundAI.class);

        turrets = corridorMap(6, true);
        core = core();
        unlock(5000f);
        Unit smart = spawn(UnitTypes.dagger, Team.crux, 118, 10);
        Walk around = walk(smart, core, 110f, 4000, turrets);
        rig.ok("с тактикой обходит турели стороной", around.closest > 135f, around);
        rig.ok("маршрут берётся сразу, а не через пару секунд", around.ticks - around.routed - 0 < 40, around.ticks - around.routed);
        rig.ok("и всё равно доходит до ядра", around.arrived && around.routed > around.ticks / 2, around);
    }

    private void toughness(){
        Building[] turrets = corridorMap(1, true);
        Building core = core();
        unlock(5000f);
        Unit light = spawn(UnitTypes.dagger, Team.crux, 118, 8);
        Walk small = walk(light, core, 110f, 4000, turrets);

        turrets = corridorMap(1, true);
        core = core();
        unlock(5000f);
        Unit heavy = spawn(UnitTypes.reign, Team.crux, 118, 8);
        Walk big = walk(heavy, core, 200f, 6000, turrets);
        rig.ok("мелочь обходит одну двойную турель", small.closest > 120f, small);
        rig.ok("гигант из-за неё крюк не делает", big.closest < 80f && big.routed > 0, big);
    }

    private void dryTurrets(){
        Building[] turrets = corridorMap(6, false);
        Building core = core();
        unlock(5000f);
        Unit unit = spawn(UnitTypes.dagger, Team.crux, 118, 10);
        Walk walk = walk(unit, core, 110f, 2500, turrets);
        rig.ok("пустые турели не пугают: дорога прямая", walk.arrived && walk.closest < 60f && walk.routed > walk.ticks / 2, walk);

        //зарядили - враг передумал
        turrets = corridorMap(6, false);
        core = core();
        unlock(5000f);
        unit = spawn(UnitTypes.dagger, Team.crux, 125, 10);
        rig.step(90);
        keepLoaded(turrets);
        Walk after = walk(unit, core, 110f, 4000, turrets);
        rig.ok("зарядили турели на ходу - враг сворачивает", after.arrived && after.closest > 135f, after);
    }

    private void otherGroundKinds(){
        for(UnitType type : new UnitType[]{UnitTypes.atrax, UnitTypes.crawler, UnitTypes.stell}){
            Building[] turrets = corridorMap(6, true);
            Building core = core();
            unlock(5000f);
            Unit unit = spawn(type, Team.crux, 118, 10);
            Walk walk = walk(unit, core, 110f, 5000, turrets);
            rig.ok(type.name + " (" + unit.controller().getClass().getSimpleName() + ") тоже обходит и доходит",
                walk.arrived && walk.closest > 100f && walk.routed > 0, walk);
        }
    }

    private void naval(){
        //слева суша с ядром, справа море; на прямой к ядру стоит островок с турелями
        rig.map(130, 70, tiles -> {
            for(int x = 24; x < 130; x++){
                for(int y = 0; y < 70; y++) tiles.getn(x, y).setFloor(Blocks.deepwater.asFloor());
            }
            for(int x = 66; x < 72; x++){
                for(int y = 8; y < 14; y++) tiles.getn(x, y).setFloor(Blocks.stone.asFloor());
            }
        });
        Building[] turrets = new Building[4];
        for(int i = 0; i < 4; i++){
            turrets[i] = rig.turret(Blocks.duo, 67 + i % 2 * 2, 9 + i / 2 * 2, Items.copper);
            turrets[i].maxHealth = turrets[i].health = 1e9f;
        }
        Building core = core();
        unlock(5000f);
        Unit ship = spawn(UnitTypes.risso, Team.crux, 118, 11);
        boolean dry = false;
        float closest = Float.MAX_VALUE;
        int routed = 0;
        for(int i = 0; i < 3000; i++){
            rig.step(1);
            if(routing(ship)) routed++;
            Tile tile = ship.tileOn();
            if(tile != null && !tile.floor().isLiquid) dry = true;
            for(Building t : turrets) closest = Math.min(closest, ship.dst(t));
        }
        rig.ok("корабль идёт по маршруту, обходя турели", routed > 1000 && closest > 120f, "подход", Mathf.round(closest), "тиков по маршруту", routed);
        rig.ok("и доплывает до берега, не выезжая на сушу", !dry && ship.x < 40f * tilesize, "x", Mathf.round(ship.x / tilesize));
    }

    private Building generator(int x, int y){
        //солнечную панель игра целью-генератором не считает (у неё снят флаг), берём РИТЭГ с запасом топлива
        Building build = rig.place(Blocks.rtgGenerator, x, y, Team.sharded);
        Rig.fill(build, Items.thorium);
        build.maxHealth = build.health = 1e9f;
        return build;
    }

    private Building[] airMap(){
        rig.map(200, 130);
        int[][] spots = {{115, 60}, {125, 60}, {120, 55}, {120, 65}};
        Building[] scatters = new Building[spots.length];
        for(int i = 0; i < spots.length; i++){
            scatters[i] = rig.turret(Blocks.scatter, spots[i][0], spots[i][1], Items.lead);
            scatters[i].maxHealth = scatters[i].health = 1e9f;
        }
        return scatters;
    }

    private void airAvoidance(){
        Building[] scatters = airMap();
        core();
        Building guarded = generator(120, 60), open = generator(60, 100);
        rig.step(5);
        unlock(0f);
        Unit control = spawn(UnitTypes.flare, Team.crux, 190, 60);
        Walk plain = walk(control, guarded, 100f, 1500, scatters);
        rig.ok("без тактики звено летит на ближний генератор под зенитки", plain.arrived && plain.closest < 120f, plain);

        scatters = airMap();
        core();
        guarded = generator(120, 60);
        open = generator(60, 100);
        rig.step(5);
        unlock(5000f);
        Unit smart = spawn(UnitTypes.flare, Team.crux, 190, 60);
        Walk around = walk(smart, open, 100f, 2000, scatters);
        rig.ok("с тактикой выбирает неприкрытый генератор", around.arrived, around);
        rig.ok("и облетает зенитки по дороге", around.closest > 190f && around.routed > 100, around);
        rig.step(200);
        RampantFlyingAI ai = (RampantFlyingAI)smart.controller();
        rig.ok("долетев, атакует именно его", ai.engaged() && ai.goal() == open && smart.dst(open) < 200f,
            "до цели", Mathf.round(smart.dst(open)));

        //цель разрушена - переключается на оставшуюся
        open.tile.setNet(Blocks.air);
        Walk next = walk(smart, guarded, 150f, 2000, scatters);
        rig.ok("цель разрушена - летит к следующей", next.arrived, next);

        //у разных пород разные цели: у горизонта это фабрики, а не генераторы
        airMap();
        core();
        generator(60, 100);
        Building factory = rig.place(Blocks.siliconSmelter, 60, 30, Team.sharded);
        factory.maxHealth = factory.health = 1e9f;
        for(Item item : new Item[]{Items.coal, Items.sand}){
            for(int i = 0; i < 30 && factory.acceptItem(factory, item); i++) factory.handleItem(factory, item);
        }
        rig.step(5);
        unlock(5000f);
        Unit horizon = spawn(UnitTypes.horizon, Team.crux, 190, 40);
        Walk bomb = walk(horizon, factory, 100f, 2000);
        rig.ok("горизонт по-прежнему идёт на фабрику", bomb.arrived && bomb.routed > 50, bomb);
    }

    private void takeover(){
        rig.map(80, 80);
        core();
        unlock(0f);
        Unit dagger = spawn(UnitTypes.dagger, Team.crux, 60, 60);
        Unit crawler = spawn(UnitTypes.crawler, Team.crux, 62, 60);
        Unit flare = spawn(UnitTypes.flare, Team.crux, 64, 60);
        Unit mono = spawn(UnitTypes.mono, Team.crux, 66, 60);
        Unit modded = spawn(UnitTypes.dagger, Team.crux, 60, 62);
        UnitController custom = new GroundAI(){};
        modded.controller(custom);
        Unit ordered = spawn(UnitTypes.dagger, Team.crux, 62, 62);
        UnitController command = new CommandAI();
        ordered.controller(command);
        Unit processor = spawn(UnitTypes.dagger, Team.crux, 64, 62);
        UnitController logicAI = new LogicAI();
        processor.controller(logicAI);
        ((LogicAI)logicAI).controlTimer = 1e9f;
        ((LogicAI)logicAI).controller = rig.place(Blocks.microProcessor, 75, 5, Team.sharded);
        //подальше от ползуна: иначе он взорвётся об этого юнита ещё до конца проверки
        Unit mine = spawn(UnitTypes.dagger, Team.sharded, 10, 75);
        mine.controller(new GroundAI());
        state.rules.teams.get(Team.green).rtsAi = true;
        Unit strategist = spawn(UnitTypes.dagger, Team.green, 68, 62);
        strategist.controller(new GroundAI());
        Class<?> monoClass = mono.controller().getClass();

        rig.step(90);
        rig.ok("пока тактики закрыты, ИИ никому не меняется", dagger.controller().getClass() == GroundAI.class
            && crawler.controller().getClass() == SuicideAI.class && flare.controller().getClass() == FlyingAI.class);

        unlock(Tactic.airAvoid.threshold + 10f);
        rig.step(90);
        rig.ok("открыт только облёт: меняется только авиация", flare.controller() instanceof RampantFlyingAI
            && dagger.controller().getClass() == GroundAI.class && crawler.controller().getClass() == SuicideAI.class);

        unlock(5000f);
        rig.step(90);
        rig.ok("открыт и обход: меняются наземные и ползуны", dagger.controller() instanceof RampantGroundAI
            && crawler.controller() instanceof RampantSuicideAI, who(dagger), who(crawler));
        rig.ok("новый ИИ привязан к своему юниту", dagger.controller().unit() == dagger && flare.controller().unit() == flare);
        rig.ok("чужой наследник (другой мод) не тронут", modded.controller() == custom);
        rig.ok("приказы игрока не тронуты", ordered.controller() == command, who(ordered));
        rig.ok("процессорное управление не тронуто", processor.controller() == logicAI, who(processor));
        rig.ok("свои юниты и команда под ИИ-стратегом не тронуты", mine.controller().getClass() == GroundAI.class
            && strategist.controller().getClass() == GroundAI.class);
        rig.ok("юниты без оружия не тронуты", mono.controller().getClass() == monoClass, who(mono));
        UnitController before = dagger.controller();
        rig.step(90);
        rig.ok("повторный обход не пересоздаёт ИИ", dagger.controller() == before);
    }

    private void disabled(){
        Building[] turrets = corridorMap(6, true);
        Building core = core();
        unlock(5000f);
        Unit unit = spawn(UnitTypes.dagger, Team.crux, 118, 10);
        rig.step(60);
        Routes.Slot slot = brain.routes.slots().find(q -> true);
        rig.ok("до выключения идёт по маршруту", routing(unit), who(unit), "клетка", unit.tileX(), unit.tileY(),
            "полей", brain.routes.slots().size, "поле готово", slot != null && slot.field() != null);
        Core.settings.put(Brain.setEnabled, false);
        keepLoaded(turrets);
        rig.step(5);
        rig.ok("мод выключен - маршрут сразу брошен", !routing(unit));
        Walk walk = walk(unit, core, 110f, 4000, turrets);
        rig.ok("и юнит доходит обычным путём", walk.arrived && walk.routed == 0, walk);
        Core.settings.put(Brain.setEnabled, true);
    }

    private void saveLoad(){
        rig.map(80, 80);
        core();
        unlock(5000f);
        spawn(UnitTypes.dagger, Team.crux, 60, 60);
        spawn(UnitTypes.flare, Team.crux, 64, 60);
        rig.step(60);
        Fi file = Core.files.local("rampant-test.msav");
        SaveIO.save(file);
        logic.reset();
        SaveIO.load(file);
        state.set(State.playing);

        Unit dagger = Groups.unit.find(u -> u.type == UnitTypes.dagger);
        Unit flare = Groups.unit.find(u -> u.type == UnitTypes.flare);
        rig.ok("после загрузки у юнитов обычный ИИ", dagger != null && flare != null
            && dagger.controller().getClass() == GroundAI.class && flare.controller().getClass() == FlyingAI.class);
        rig.ok("опыт ИИ сохранился вместе с картой", brain.experience.stored() >= 5000f, brain.experience.stored());
        rig.step(90);
        rig.ok("и вскоре ИИ снова заменён", dagger.controller() instanceof RampantGroundAI && flare.controller() instanceof RampantFlyingAI);
        file.delete();
    }

    private void waves(){
        rig.map(130, 70, tiles -> tiles.getn(118, 40).setOverlay(Blocks.spawn));
        core();
        unlock(5000f);
        SpawnGroup group = new SpawnGroup(UnitTypes.dagger);
        group.unitAmount = 5;
        state.rules.spawns = Seq.with(group);
        logic.runWave();
        rig.step(300);
        Seq<Unit> enemies = Groups.unit.copy(new Seq<>()).select(u -> u.team == Team.crux);
        rig.ok("юниты настоящей волны получают новый ИИ и идут по маршруту",
            enemies.size >= 5 && !enemies.contains(u -> !routing(u)), enemies.size);
        Routes.Slot slot = brain.routes.slots().find(s -> !s.air);
        rig.ok("дорога проложена от точки появления", slot != null && slot.field() != null && slot.field().paths.length > 0);

        //все враги погибли - поле со временем забывается
        enemies.each(Unit::kill);
        rig.step(900);
        rig.ok("ненужные поля выбрасываются", brain.routes.slots().isEmpty(), brain.routes.slots().size);
    }

    /** То же самое, но с настоящим фоновым потоком, как в игре. */
    private void background(){
        Building[] turrets = corridorMap(6, true);
        Building core = core();
        unlock(5000f);
        Unit unit = spawn(UnitTypes.dagger, Team.crux, 118, 10);
        Walk result = new Walk();
        while(result.ticks < 4000){
            rig.step(1);
            result.ticks++;
            if(routing(unit)) result.routed++;
            for(Building t : turrets) result.closest = Math.min(result.closest, unit.dst(t));
            result.toGoal = Math.min(result.toGoal, unit.dst(core));
            if(unit.dst(core) <= 110f){
                result.arrived = true;
                break;
            }
            //игра идёт 60 тиков в секунду; здесь даём потоку расчёта немного настоящего времени
            Threads.sleep(1);
        }
        rig.ok("с фоновым потоком всё так же работает", result.arrived && result.closest > 135f, result);
        boolean thread = Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.getName().equals("rampant-paths") && t.isDaemon());
        rig.ok("расчёт идёт в своём фоновом потоке", thread);
    }

    private void bigMap(){
        brain.routes.setExecutor(Runnable::run);
        try{
            Rand random = new Rand(5);
            rig.map(1000, 1000, tiles -> {
                for(int[] p : new int[][]{{990, 990}, {990, 20}, {20, 990}, {500, 990}}){
                    tiles.getn(p[0], p[1]).setOverlay(Blocks.spawn);
                }
                for(int i = 0; i < 60000; i++){
                    int x = random.random(30, 960), y = random.random(30, 960);
                    tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            });
            for(int i = 0; i < 800; i++){
                int x = random.random(30, 960), y = random.random(30, 960);
                rig.turret(i % 2 == 0 ? Blocks.duo : Blocks.scatter, x, y, i % 2 == 0 ? Items.copper : Items.lead);
            }
            for(int i = 0; i < 200; i++){
                generator(random.random(30, 960), random.random(30, 960));
            }
            core();
            unlock(5000f);
            for(UnitType type : new UnitType[]{UnitTypes.dagger, UnitTypes.fortress, UnitTypes.reign, UnitTypes.atrax, UnitTypes.flare, UnitTypes.zenith}){
                for(int i = 0; i < 100; i++) spawn(type, Team.crux, 900 + i % 10 * 3, 900 + i / 10 * 3);
            }
            brain.perf.reset();
            rig.step(900);
            //долетевшие до цели атакуют уже обычным движением - маршрут им больше не нужен
            int routed = Groups.unit.count(u -> routing(u) || u.controller() instanceof RampantFlyingAI f && f.engaged());
            for(UnitType type : new UnitType[]{UnitTypes.dagger, UnitTypes.fortress, UnitTypes.reign, UnitTypes.atrax, UnitTypes.flare, UnitTypes.zenith}){
                Log.info("[RAMPANTTEST]      @: по маршруту @, атакуют @, всего @", type.name,
                    Groups.unit.count(u -> u.type == type && routing(u)),
                    Groups.unit.count(u -> u.type == type && u.controller() instanceof RampantFlyingAI f && f.engaged()),
                    Groups.unit.count(u -> u.type == type && u.team == Team.crux));
            }
            int total = Groups.unit.count(u -> u.team == Team.crux);
            Log.info("[RAMPANTTEST]      1000x1000: полей @, юнитов по маршрутам @ из @", brain.routes.slots().size, routed, total);
            var snapshot = brain.perf.snapshot;
            var solve = brain.perf.solve;
            Log.info("[RAMPANTTEST]      копия для маршрутов (игровой поток): среднее @ мс, худшее @ мс, раз @",
                Strings.fixed(snapshot.average, 2), Strings.fixed(snapshot.worst, 2), snapshot.count);
            Log.info("[RAMPANTTEST]      расчёт всех полей (фоновый поток): среднее @ мс, худшее @ мс, раз @",
                Strings.fixed(solve.average, 1), Strings.fixed(solve.worst, 1), solve.count);
            rig.ok("на огромной карте почти все идут по маршрутам", routed > total * 0.9f, routed, "из", total);
            rig.ok("игровой поток тратит на маршруты мало", snapshot.count > 0 && snapshot.average < 30f);
        }finally{
            brain.routes.setExecutor(null);
        }
    }
}
