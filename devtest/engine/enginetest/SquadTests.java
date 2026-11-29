package enginetest;

import arc.*;
import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/** Этап 3: сбор отрядов, саппорты, проломы и зов о помощи. */
public class SquadTests{
    private final Rig rig;
    private final Brain brain;

    public SquadTests(Rig rig){
        this.rig = rig;
        brain = rig.brain;
    }

    public void run(){
        Core.settings.put(Brain.setEnabled, true);
        Core.settings.put(Brain.setRecon, false);
        Core.settings.put(Experience.setDebugXp, -1);
        brain.routes.setExecutor(Runnable::run);
        try{
            gating();
            together();
            stragglers();
            losses();
            dryCancel();
            underFire();
            airTogether();
            loiter(UnitTypes.flare, Blocks.duo);
            loiter(UnitTypes.horizon, Blocks.duo);
            //для сравнения - умеющий лететь боком. Орудия zenith бьют дальше дуо: перед ними он уже
            //стрелял бы с точки сбора, а не ждал, поэтому турели тут подальнобойнее
            loiter(UnitTypes.zenith, Blocks.salvo);
            escort();
            sharing();
            escortAround();
            navalSupport();
            breach();
            callForHelp();
            relief();
            membership();
            crowd();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    void unlock(Tactic tactic){
        state.rules.tags.put(Experience.tagXp, String.valueOf(tactic.threshold + 10f));
    }

    Building core(){
        Building core = world.build(10, 10);
        core.maxHealth = core.health = 1e9f;
        return core;
    }

    Unit spawn(UnitType type, int tx, int ty){
        Unit unit = type.spawn(Team.crux, tx * tilesize, ty * tilesize);
        unit.maxHealth = unit.health = 1e9f;
        return unit;
    }

    static boolean holding(Unit unit){
        if(unit.controller() instanceof RampantGroundAI g) return g.holding();
        if(unit.controller() instanceof RampantSuicideAI s) return s.holding();
        if(unit.controller() instanceof RampantFlyingAI f) return f.holding();
        return false;
    }

    static Squad squadOf(Unit unit){
        return unit.controller() instanceof SquadMember m ? m.member().squad() : null;
    }

    static Unit anchorOf(Unit unit){
        return unit.controller() instanceof SquadMember m ? m.member().anchor() : null;
    }

    private static boolean following(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.following();
    }

    /** Крутит тики; пока идёт игровой фоновый поиск пути, даёт ему немного настоящего времени. */
    void tick(){
        rig.step(1);
        Threads.sleep(1);
    }

    void ticks(int count){
        for(int i = 0; i < count; i++) rig.step(1);
    }

    /** Стена поперёк карты с одним проходом, а за ним турели: обойти их нельзя, только пройти под огнём. */
    Building[] chokeMap(boolean pen){
        rig.map(150, 70, tiles -> {
            for(int y = 0; y < 70; y++){
                if(y < 30 || y > 40) tiles.getn(60, y).setBlock(Blocks.stoneWall);
            }
            if(pen){
                //закуток, из которого не выйти
                for(int x = 104; x <= 112; x++){
                    for(int y = 43; y <= 51; y++){
                        if(x == 104 || x == 112 || y == 43 || y == 51) tiles.getn(x, y).setBlock(Blocks.stoneWall);
                    }
                }
            }
        });
        Building[] turrets = new Building[5];
        for(int i = 0; i < turrets.length; i++){
            turrets[i] = rig.turret(Blocks.duo, 50, 31 + i * 2, Items.copper);
            turrets[i].maxHealth = turrets[i].health = 1e9f;
        }
        return turrets;
    }

    static void keepLoaded(Building[] turrets){
        for(Building t : turrets) Rig.fill(t, Items.copper);
    }

    private static void drain(Building[] turrets){
        for(Building t : turrets){
            ItemTurret.ItemTurretBuild turret = (ItemTurret.ItemTurretBuild)t;
            turret.ammo.clear();
            turret.totalAmmo = 0;
        }
    }

    private static class Charge{
        /** Тики, на которых юниты впервые оказались под огнём, по порядку. */
        final IntSeq entries = new IntSeq();
        int firstHold = -1, firstGather = -1, firstAssault = -1, holdsUnderFire;
        float gatherClosest = Float.MAX_VALUE;

        int spread(int count){
            return entries.size < count ? Integer.MAX_VALUE : entries.get(count - 1) - entries.get(0);
        }

        @Override
        public String toString(){
            return "под огонь вошло " + entries.size + " " + entries.toString(",") + ", сбор с " + firstGather
                + ", удар с " + firstAssault + ", ближе всего во время сбора " + Mathf.round(gatherClosest);
        }
    }

    /** Ведёт группу на турели и записывает, когда кто вошёл под огонь. */
    private Charge charge(Seq<Unit> units, Building[] turrets, float range, int limit, boolean reload){
        Charge result = new Charge();
        IntSet entered = new IntSet();
        for(int t = 0; t < limit; t++){
            if(reload && t % 60 == 0) keepLoaded(turrets);
            tick();
            boolean gathering = false;
            for(Squad squad : brain.squads.list()){
                if(squad.state() == Squad.State.gather) gathering = true;
                if(squad.state() == Squad.State.assault && result.firstAssault < 0) result.firstAssault = t;
            }
            if(gathering && result.firstGather < 0) result.firstGather = t;
            for(Unit unit : units){
                float closest = Float.MAX_VALUE;
                for(Building b : turrets) closest = Math.min(closest, unit.dst(b));
                Squad squad = squadOf(unit);
                if(squad != null && squad.state() == Squad.State.gather) result.gatherClosest = Math.min(result.gatherClosest, closest);
                if(holding(unit)){
                    if(result.firstHold < 0) result.firstHold = t;
                    if(closest <= range) result.holdsUnderFire++;
                }
                if(closest <= range && entered.add(unit.id)) result.entries.add(t);
            }
            if(entered.size == units.size) break;
        }
        return result;
    }

    /** Колонна по одному с большими промежутками. */
    private Seq<Unit> column(UnitType type, int count, int fromX, int step, int y){
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < count; i++) units.add(spawn(type, fromX + i * step, y));
        return units;
    }

    // --- наборы ---

    private void gating(){
        chokeMap(false);
        core();
        unlock(Tactic.groundAvoid);
        Seq<Unit> units = column(UnitTypes.dagger, 5, 95, 4, 35);
        ticks(120);
        rig.ok("пока отрядные тактики закрыты, отрядов нет", brain.squads.list().isEmpty()
            && units.get(0).controller() instanceof RampantGroundAI, brain.squads.list().size);

        unlock(Tactic.rally);
        ticks(30);
        rig.ok("открылся сбор - юниты разбиты на отряды", brain.squads.list().size == 1
            && !units.contains(u -> squadOf(u) == null), brain.squads.list().size);
        logic.reset();
        rig.ok("новая карта - отряды забыты", brain.squads.list().isEmpty() && brain.squads.hotspots.all().isEmpty());
    }

    private void together(){
        Building[] turrets = chokeMap(false);
        core();
        unlock(Tactic.groundAvoid);
        Seq<Unit> units = column(UnitTypes.dagger, 8, 92, 5, 35);
        Charge plain = charge(units, turrets, 162f, 2500, true);
        rig.ok("без сбора враг подставляется по одному", plain.entries.size == 8 && plain.spread(6) > 250
            && plain.firstHold < 0, plain);

        turrets = chokeMap(false);
        core();
        unlock(Tactic.rally);
        units = column(UnitTypes.dagger, 8, 92, 5, 35);
        Charge together = charge(units, turrets, 162f, 3000, true);
        rig.ok("со сбором отряд копится вне досягаемости турелей", together.firstGather >= 0 && together.firstHold >= 0
            && together.gatherClosest > 165f && together.holdsUnderFire == 0, together);
        rig.ok("и бьёт разом", together.entries.size == 8 && together.firstAssault >= 0 && together.spread(6) < 130,
            together);
        rig.ok("не дожидаясь срока, раз все подошли", together.firstAssault - together.firstGather < SquadRules.rallyTimeout - 60f,
            together.firstAssault - together.firstGather);

        //после удара отряд не замирает снова прямо перед турелями
        int again = 0;
        for(int t = 0; t < 600; t++){
            tick();
            for(Unit unit : units) if(holding(unit)) again++;
        }
        rig.ok("ударив, снова не копится", again == 0, again);
    }

    /** Отряд, в котором половина застряла и никогда не придёт. */
    Seq<Unit> stuckSquad(){
        Seq<Unit> units = column(UnitTypes.dagger, 3, 92, 4, 35);
        for(int i = 0; i < 3; i++) units.add(spawn(UnitTypes.dagger, 106 + i * 2, 47));
        return units;
    }

    /** Ждёт, пока отряд первого юнита начнёт копиться. @return сколько тиков прошло, -1 - не начал */
    int awaitGather(Unit unit, Building[] turrets){
        for(int t = 0; t < 1500; t++){
            if(t % 60 == 0) keepLoaded(turrets);
            tick();
            Squad squad = squadOf(unit);
            if(squad != null && squad.state() == Squad.State.gather) return t;
        }
        return -1;
    }

    private void stragglers(){
        Building[] turrets = chokeMap(true);
        core();
        unlock(Tactic.rally);
        Seq<Unit> units = stuckSquad();
        Unit leader = units.get(0);
        rig.ok("отряд с застрявшими тоже начинает сбор", awaitGather(leader, turrets) >= 0
            && squadOf(leader).size() == 6, squadOf(leader) == null ? 0 : squadOf(leader).size());
        Squad squad = squadOf(leader);
        int waited = 0;
        while(squad.state() == Squad.State.gather && waited < 2000){
            if(waited % 60 == 0) keepLoaded(turrets);
            tick();
            waited++;
        }
        rig.ok("отставших ждут около 20 секунд и бьют без них", squad.state() == Squad.State.assault
            && waited > SquadRules.rallyTimeout - 90f && waited <= SquadRules.rallyTimeout + 30f, "тиков", waited);
        ticks(30);
        rig.ok("недождавшиеся выходят из отряда", squad.size() == 3 && squadOf(units.get(4)) != null
            && squadOf(units.get(4)) != squad, "в отряде", squad.size());
    }

    private void losses(){
        Building[] turrets = chokeMap(true);
        core();
        unlock(Tactic.rally);
        Seq<Unit> units = stuckSquad();
        Unit leader = units.get(0);
        awaitGather(leader, turrets);
        Squad squad = squadOf(leader);
        ticks(60);
        boolean waiting = squad != null && squad.state() == Squad.State.gather;
        //шесть бойцов по 1e9: 4% общего здоровья
        leader.health -= 0.24e9f;
        ticks(30);
        rig.ok("потери во время сбора - ударить сразу", waiting && squad.state() == Squad.State.assault, waiting,
            squad == null ? null : squad.state());
    }

    private void dryCancel(){
        Building[] turrets = chokeMap(true);
        core();
        unlock(Tactic.rally);
        Seq<Unit> units = stuckSquad();
        Unit leader = units.get(0);
        awaitGather(leader, turrets);
        Squad squad = squadOf(leader);
        drain(turrets);
        int waited = 0;
        while(squad != null && squad.state() == Squad.State.gather && waited < 1500){
            tick();
            waited++;
        }
        rig.ok("турели опустели - сбор отменяется, не дожидаясь срока", squad != null && squad.state() == Squad.State.march
            && waited < SquadRules.rallyTimeout - 120f, "тиков", waited, squad == null ? null : squad.state());
        float x = leader.x;
        for(int i = 0; i < 300; i++) tick();
        rig.ok("и отряд идёт дальше", leader.x < x - 60f && !holding(leader), Mathf.round(x), Mathf.round(leader.x));
    }

    private void underFire(){
        Building[] turrets = chokeMap(false);
        core();
        unlock(Tactic.rally);
        Seq<Unit> units = column(UnitTypes.dagger, 6, 61, 1, 35);
        Unit first = units.get(0);
        float lastX = first.x, lastY = first.y, walked = 0f;
        int held = 0;
        for(int t = 0; t < 400; t++){
            if(t % 60 == 0) keepLoaded(turrets);
            tick();
            walked += first.dst(lastX, lastY);
            lastX = first.x;
            lastY = first.y;
            for(Unit unit : units) if(holding(unit)) held++;
        }
        //мерить по пройденному пути: из огня дорога может выходить и вдоль края, а не прямо к ядру
        rig.ok("оказавшиеся под огнём не стоят", held == 0 && walked > 150f, held, Mathf.round(walked));
    }

    private Building[] airChoke(){
        rig.map(220, 130);
        int[][] spots = {{52, 65}, {68, 65}, {60, 57}, {60, 73}};
        Building[] scatters = new Building[spots.length];
        for(int i = 0; i < spots.length; i++){
            scatters[i] = rig.turret(Blocks.scatter, spots[i][0], spots[i][1], Items.lead);
            scatters[i].maxHealth = scatters[i].health = 1e9f;
        }
        //единственная цель, и вся под зенитками: облететь нечего
        Building generator = rig.place(Blocks.rtgGenerator, 60, 65, Team.sharded);
        Rig.fill(generator, Items.thorium);
        generator.maxHealth = generator.health = 1e9f;
        ticks(5);
        return scatters;
    }

    private Charge airCharge(Building[] scatters, Seq<Unit> units){
        Charge result = new Charge();
        IntSet entered = new IntSet();
        for(int t = 0; t < 1800 && entered.size < units.size; t++){
            if(t % 30 == 0) for(Building b : scatters) Rig.fill(b, Items.lead);
            rig.step(1);
            for(Unit unit : units){
                float closest = Float.MAX_VALUE;
                for(Building b : scatters) closest = Math.min(closest, unit.dst(b));
                Squad squad = squadOf(unit);
                if(squad != null && squad.state() == Squad.State.gather){
                    if(result.firstGather < 0) result.firstGather = t;
                    result.gatherClosest = Math.min(result.gatherClosest, closest);
                }
                if(squad != null && squad.state() == Squad.State.assault && result.firstAssault < 0) result.firstAssault = t;
                if(holding(unit) && result.firstHold < 0) result.firstHold = t;
                if(closest <= 222f && entered.add(unit.id)) result.entries.add(t);
            }
        }
        return result;
    }

    private void airTogether(){
        Building[] scatters = airChoke();
        core();
        unlock(Tactic.groundAvoid);
        //разброс пуль зениток и отброс от них сдвигают звенья: обе половины получают одни и те же случайности
        Mathf.rand.setSeed(12345);
        Charge plain = airCharge(scatters, column(UnitTypes.flare, 6, 150, 7, 65));

        scatters = airChoke();
        core();
        unlock(Tactic.rally);
        Mathf.rand.setSeed(12345);
        Charge together = airCharge(scatters, column(UnitTypes.flare, 6, 150, 7, 65));
        rig.ok("звенья копятся перед зенитками", together.firstGather >= 0 && together.firstHold >= 0
            && together.gatherClosest > 222f, together);
        rig.ok("и влетают кучнее, чем без сбора", together.entries.size == 6 && together.spread(5) < plain.spread(5)
            //ждут, кружа у точки сбора, поэтому тик в тик не получится: «разом» - это в пределах секунды.
            //Плюс шаг отряда (15 тиков): готовность считают раз в шаг, и удар может прийтись на шаг раньше -
            //тогда последние ещё подлетают (замерено 61-67 против обычных 40-55; без сбора 72-97)
            && together.spread(5) <= 75, "со сбором", together.spread(5), "без", plain.spread(5));
    }

    /**
     * Долгое ожидание в воздухе: трое ждут троих, которым не долететь. Звенья умеют лететь только носом
     * вперёд, и ждущие не должны уползать под огонь.
     */
    private void loiter(UnitType type, Block block){
        rig.map(150, 70);
        //сплошная линия по всей высоте карты: не облететь
        int[] rows = {3, 11, 19, 25, 31, 33, 35, 37, 39, 45, 51, 59, 66};
        Building[] turrets = new Building[rows.length];
        for(int i = 0; i < rows.length; i++){
            turrets[i] = rig.turret(block, 50, rows[i], Items.copper);
            turrets[i].maxHealth = turrets[i].health = 1e9f;
        }
        core();
        unlock(Tactic.rally);
        Seq<Unit> free = new Seq<>(), stuck = new Seq<>();
        for(int i = 0; i < 3; i++) free.add(spawn(type, 90 + i * 3, 34 + i % 2 * 2));
        for(int i = 0; i < 3; i++) stuck.add(spawn(type, 101 + i * 3, 40 + i % 2 * 2));

        int gather = -1, waited = 0, held = 0, burned = 0;
        float farthest = 0f;
        for(int t = 0; t < 1500; t++){
            if(t % 60 == 0) keepLoaded(turrets);
            pin(stuck);
            tick();
            pin(stuck);
            Squad squad = squadOf(free.get(0));
            if(squad == null || squad.state() != Squad.State.gather){
                if(gather >= 0) break;
                continue;
            }
            if(gather < 0) gather = t;
            //первые три секунды звенья ещё подлетают и гасят скорость
            if(t - gather < 180) continue;
            for(Unit unit : free){
                waited++;
                if(holding(unit)) held++;
                if(brain.squads.dangerousAt(unit.team, true, squad.toughness(), unit.x, unit.y)) burned++;
                farthest = Math.max(farthest, unit.dst(squad.rallyX(), squad.rallyY()));
            }
        }
        rig.ok(type.name + ": ждущие кружат у точки сбора и под огонь не лезут", waited > 2000
            && held > waited * 0.95f && burned == 0 && farthest < 120f,
            "ждали", waited / 3, "стояли", held, "под огнём", burned, "дальше всего", Mathf.round(farthest));
    }

    /** Держит юнитов на тех местах, где они появились. */
    private final ObjectMap<Unit, Vec2> pinnedAt = new ObjectMap<>();

    private void pin(Seq<Unit> units){
        for(Unit unit : units){
            Vec2 at = pinnedAt.get(unit, () -> new Vec2(unit.x, unit.y));
            unit.set(at.x, at.y);
            unit.vel.setZero();
        }
    }

    private static float ahead(Unit support, Unit anchor, Building core){
        float dx = core.x - anchor.x, dy = core.y - anchor.y;
        return ((support.x - anchor.x) * dx + (support.y - anchor.y) * dy) / Mathf.len(dx, dy);
    }

    private void escort(){
        rig.map(180, 60);
        Building core = core();
        unlock(Tactic.rally);
        Unit fortress = spawn(UnitTypes.fortress, 150, 30), pulsar = spawn(UnitTypes.pulsar, 140, 30);
        ticks(900);
        rig.ok("без тактики быстрый саппорт убегает вперёд", pulsar.dst(fortress) > 150f && anchorOf(pulsar) == null,
            Mathf.round(pulsar.dst(fortress)));

        rig.map(180, 60);
        core = core();
        unlock(Tactic.support);
        fortress = spawn(UnitTypes.fortress, 150, 30);
        pulsar = spawn(UnitTypes.pulsar, 140, 30);
        ticks(300);
        float worst = 0f;
        int followed = 0;
        for(int t = 0; t < 600; t++){
            tick();
            worst = Math.max(worst, pulsar.dst(fortress));
            if(following(pulsar)) followed++;
        }
        float reach = Supports.auraReach(UnitTypes.pulsar) + fortress.hitSize / 2f;
        rig.ok("саппорт берёт крепкого под опеку", anchorOf(pulsar) == fortress && anchorOf(fortress) == null && followed == 600,
            followed);
        rig.ok("и держится в радиусе своей ауры", worst < reach, "худшее", Mathf.round(worst), "радиус", Mathf.round(reach));
        rig.ok("позади, а не впереди него", ahead(pulsar, fortress, core) < 0f, Mathf.round(ahead(pulsar, fortress, core)));

        fortress.kill();
        ticks(30);
        float x = pulsar.x;
        for(int t = 0; t < 120; t++) tick();
        rig.ok("опекаемый погиб - саппорт идёт сам", anchorOf(pulsar) == null && !following(pulsar) && pulsar.x < x - 30f,
            Mathf.round(x), Mathf.round(pulsar.x));
    }

    private void sharing(){
        rig.map(120, 60);
        core();
        unlock(Tactic.support);
        Unit first = spawn(UnitTypes.fortress, 90, 24), second = spawn(UnitTypes.fortress, 90, 38);
        Unit a = spawn(UnitTypes.pulsar, 94, 30), b = spawn(UnitTypes.pulsar, 94, 32);
        ticks(60);
        rig.ok("саппорты делят сильных между собой", anchorOf(a) != null && anchorOf(b) != null && anchorOf(a) != anchorOf(b)
            && (anchorOf(a) == first || anchorOf(a) == second));
        Unit kept = anchorOf(a);
        ticks(600);
        rig.ok("и не меняются опекаемыми туда-сюда", anchorOf(a) == kept);

        rig.map(120, 60);
        core();
        unlock(Tactic.support);
        Unit nova = spawn(UnitTypes.nova, 90, 30), pulsar = spawn(UnitTypes.pulsar, 92, 30);
        ticks(60);
        rig.ok("саппорты не ходят друг за другом", anchorOf(nova) == null && anchorOf(pulsar) == null);
        Unit dagger = spawn(UnitTypes.dagger, 91, 31);
        ticks(60);
        rig.ok("мелкому саппорту годится и кинжал, а тому, кто крепче кинжала, - нет",
            anchorOf(nova) == dagger && anchorOf(pulsar) == null && anchorOf(dagger) == null);
    }

    private void escortAround(){
        rig.map(180, 70, tiles -> {
            for(int y = 20; y <= 46; y++) tiles.getn(126, y).setBlock(Blocks.stoneWall);
        });
        core();
        unlock(Tactic.support);
        Unit fortress = spawn(UnitTypes.fortress, 116, 32), pulsar = spawn(UnitTypes.pulsar, 136, 32);
        float before = pulsar.dst(fortress);
        int routed = 0;
        for(int t = 0; t < 1800; t++){
            tick();
            if(pulsar.controller() instanceof RampantGroundAI g && g.routing()) routed++;
        }
        rig.ok("отставший за стеной саппорт обходит её и догоняет", anchorOf(pulsar) == fortress && routed > 60
            && pulsar.dst(fortress) < 80f, Mathf.round(before), Mathf.round(pulsar.dst(fortress)), "по маршруту", routed);
    }

    private void navalSupport(){
        rig.map(120, 80, tiles -> {
            for(int x = 80; x < 120; x++){
                for(int y = 0; y < 80; y++) tiles.getn(x, y).setFloor(Blocks.deepwater.asFloor());
            }
        });
        core();
        unlock(Tactic.support);
        Unit inland = spawn(UnitTypes.fortress, 55, 40), oxynoe = spawn(UnitTypes.oxynoe, 84, 40);
        ticks(30);
        rig.ok("корабль не берётся прикрывать того, до кого с воды не достать", anchorOf(oxynoe) == null);
        Unit shore = spawn(UnitTypes.fortress, 77, 44);
        ticks(30);
        rig.ok("а идущего берегом - берётся", anchorOf(oxynoe) == shore && anchorOf(oxynoe) != inland);
    }

    private void breakWalls(int tx, int ty, int count){
        for(int i = 0; i < count; i++){
            rig.place(Blocks.copperWall, tx, ty + i, Team.sharded).kill();
        }
    }

    private void breach(){
        rig.map(200, 90);
        Building core = core();
        unlock(Tactic.callBreach);
        Unit near = spawn(UnitTypes.dagger, 130, 40);
        //дальше радиуса зачисления - это другой отряд, но в радиусе отклика на пролом
        Unit group = spawn(UnitTypes.dagger, 151, 40);
        ticks(60);
        rig.ok("двое поодаль - два отряда", squadOf(near) != null && squadOf(group) != null && squadOf(near) != squadOf(group));
        breakWalls(40, 70, 3);
        rig.ok("постройки, разрушенные без врагов рядом, - не пролом", brain.squads.hotspots.all().isEmpty(),
            brain.squads.hotspots.all().size());

        breakWalls((int)(near.x / tilesize) - 12, 56, 1);
        rig.ok("одна постройка - ещё не пролом", brain.squads.hotspots.nearest(Hotspots.Kind.breach, Team.crux.id,
            near.x, near.y, 400f) == null);
        int spotX = (int)(near.x / tilesize) - 12;
        breakWalls(spotX, 57, 2);
        Hotspots.Spot spot = brain.squads.hotspots.nearest(Hotspots.Kind.breach, Team.crux.id, near.x, near.y, 400f);
        rig.ok("несколько рядом со своими - пролом", spot != null);
        if(spot == null) return;

        float closestNear = Float.MAX_VALUE, closestGroup = Float.MAX_VALUE;
        int rushed = 0;
        for(int t = 0; t < 900; t++){
            tick();
            closestNear = Math.min(closestNear, near.dst(spot.x(), spot.y()));
            closestGroup = Math.min(closestGroup, group.dst(spot.x(), spot.y()));
            if(near.controller() instanceof RampantGroundAI g && g.rushing()) rushed++;
        }
        rig.ok("свои рядом бегут в пролом", rushed > 30 && closestNear <= Squads.arriveRadius + 2f,
            "тиков напрямик", rushed, "подошёл на", Mathf.round(closestNear));
        rig.ok("и соседний отряд присоединяется", closestGroup <= Squads.arriveRadius + 2f, Mathf.round(closestGroup));
        for(int t = 0; t < 3000 && near.dst(core) > 120f; t++) tick();
        rig.ok("из пролома идут дальше к ядру", near.dst(core) <= 120f, Mathf.round(near.dst(core)));

        rig.map(200, 90);
        core();
        unlock(Tactic.support);
        near = spawn(UnitTypes.dagger, 130, 40);
        ticks(60);
        breakWalls(118, 56, 3);
        rig.ok("пока тактика закрыта, проломы не отмечаются", brain.squads.hotspots.all().isEmpty());
    }

    private void callForHelp(){
        Building[] turrets = chokeMap(true);
        core();
        unlock(Tactic.callBreach);
        Seq<Unit> units = stuckSquad();
        Unit leader = units.get(0);
        awaitGather(leader, turrets);
        Squad squad = squadOf(leader);
        ticks(60);
        boolean waiting = squad != null && squad.state() == Squad.State.gather;

        spawn(UnitTypes.dagger, 63, 35).kill();
        ticks(20);
        rig.ok("одна гибель мелкого - ещё не зов", waiting && squad.state() == Squad.State.gather, waiting);
        for(int i = 0; i < 3; i++) spawn(UnitTypes.dagger, 63, 34 + i).kill();
        boolean called = brain.squads.hotspots.nearest(Hotspots.Kind.call, Team.crux.id,
            63 * tilesize, 35 * tilesize, 100f) != null;
        ticks(30);
        rig.ok("свои гибнут под огнём - копившийся отряд идёт на помощь", called && squad != null
            && squad.state() == Squad.State.assault, called, squad == null ? null : squad.state());

        Hotspots.Spot spot = brain.squads.hotspots.all().isEmpty() ? null : brain.squads.hotspots.all().get(0);
        ticks((int)Hotspots.Kind.call.life + 30);
        rig.ok("зов со временем забывается", spot != null && !brain.squads.hotspots.all().contains(spot));

        brain.squads.hotspots.clear();
        chokeMap(false);
        core();
        unlock(Tactic.callBreach);
        spawn(UnitTypes.dagger, 120, 35).kill();
        spawn(UnitTypes.dagger, 120, 34).kill();
        spawn(UnitTypes.dagger, 120, 36).kill();
        spawn(UnitTypes.dagger, 120, 37).kill();
        rig.ok("гибель там, где не стреляют, помощи не зовёт", brain.squads.hotspots.all().isEmpty());
    }

    private void relief(){
        Building[] turrets = chokeMap(false);
        core();
        unlock(Tactic.callBreach);
        Unit unit = spawn(UnitTypes.dagger, 140, 35);
        ticks(150);
        keepLoaded(turrets);
        ticks(60);
        RouteField before = unit.controller() instanceof RampantGroundAI g && g.routeSlot() != null ? g.routeSlot().field() : null;
        int node = 130 + 35 * 150;
        int distBefore = before == null ? -1 : before.dist[node];

        //место пролома - под огнём, рядом должен быть кто-то из своих
        Unit scout = spawn(UnitTypes.dagger, 70, 35);
        breakWalls(65, 34, 3);
        scout.remove();
        keepLoaded(turrets);
        ticks(150);
        RouteField after = unit.controller() instanceof RampantGroundAI g && g.routeSlot() != null ? g.routeSlot().field() : null;
        int distAfter = after == null ? -1 : after.dist[node];
        rig.ok("у пролома дорога под огнём становится «дешевле»", distBefore > 0 && distAfter > 0 && distAfter < distBefore,
            distBefore, "->", distAfter);
    }

    private void membership(){
        rig.map(120, 60);
        core();
        unlock(Tactic.callBreach);
        Seq<Unit> units = column(UnitTypes.dagger, 4, 90, 2, 30);
        ticks(40);
        Unit carried = units.get(1);
        Squad squad = squadOf(units.get(0));
        boolean four = squad != null && squad.size() == 4;
        //так юнита забирает грузовой транспорт
        carried.remove();
        ticks(20);
        rig.ok("подобранный транспортом выбывает из отряда", four && squad.size() == 3 && squadOf(carried) == null,
            four, squad == null ? 0 : squad.size());
        carried.set(units.get(0).x + 8f, units.get(0).y);
        carried.add();
        ticks(20);
        rig.ok("высаженный возвращается в отряд", squadOf(carried) != null && squadOf(carried) == squadOf(units.get(0)));

        Unit far = spawn(UnitTypes.dagger, 20, 50);
        Unit flyer = spawn(UnitTypes.flare, 91, 30);
        Unit spider = spawn(UnitTypes.atrax, 92, 31);
        ticks(40);
        rig.ok("далёкие, летающие и пауки - в своих отрядах", squadOf(far) != squadOf(units.get(0))
            && squadOf(flyer) != null && squadOf(flyer).flying() && squadOf(spider) != null
            && squadOf(spider) != squadOf(units.get(0)) && !squadOf(units.get(0)).flying());

        Seq<Unit> crowd = column(UnitTypes.dagger, 50, 100, 0, 20);
        ticks(40);
        boolean capped = !brain.squads.list().contains(s -> s.size() > SquadRules.maxSize);
        rig.ok("в отряде не больше положенного", capped && !crowd.contains(u -> squadOf(u) == null),
            brain.squads.list().size);

        Core.settings.put(Brain.setEnabled, false);
        ticks(10);
        rig.ok("мод выключен - никто не стоит и не ходит под опекой", !units.contains(u -> holding(u) || following(u)));
        Core.settings.put(Brain.setEnabled, true);
        state.rules.tags.put(Experience.tagXp, "0");
        ticks(30);
        rig.ok("тактики закрылись - отряды распущены", brain.squads.list().isEmpty() && squadOf(units.get(0)) == null);
    }

    private void crowd(){
        rig.map(300, 300);
        core();
        Building[] turrets = new Building[40];
        for(int i = 0; i < turrets.length; i++){
            turrets[i] = rig.turret(Blocks.duo, 120 + i % 8 * 3, 100 + i / 8 * 25, Items.copper);
            turrets[i].maxHealth = turrets[i].health = 1e9f;
        }
        unlock(Tactic.callBreach);
        Rand random = new Rand(7);
        UnitType[] types = {UnitTypes.dagger, UnitTypes.mace, UnitTypes.fortress, UnitTypes.nova, UnitTypes.pulsar, UnitTypes.flare};
        for(int i = 0; i < 600; i++){
            spawn(types[i % types.length], random.random(190, 280), random.random(60, 260));
        }
        brain.perf.reset();
        ticks(1200);
        var timer = brain.perf.squads;
        int squads = brain.squads.list().size;
        int escorting = 0;
        for(Squad squad : brain.squads.list()) escorting += squad.escorting();
        Log.info("[RAMPANTTEST]      600 юнитов: отрядов @, саппортов при сильных @, пересмотр @ мс в среднем, @ мс худший, раз @",
            squads, escorting, Strings.fixed(timer.average, 2), Strings.fixed(timer.worst, 2), timer.count);
        rig.ok("пересмотр отрядов дёшев", timer.count > 0 && timer.average < 8f, Strings.fixed(timer.average, 2));
        rig.ok("саппорты в толпе нашли опекаемых", escorting > 150, escorting);
    }
}
