package enginetest;

import arc.*;
import arc.func.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.*;
import rampant.*;
import rampant.ai.*;
import rampant.intel.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Прицельный десант: пауков везут за оборону - к питанию и подвозу боеприпасов. */
public class AirdropTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests help;
    /** Что подпитывать патронами, пока идут тики. */
    private final Seq<Building> copper = new Seq<>(), lead = new Seq<>(), drills = new Seq<>();
    /** Электростанция последней карты: генераторы, узел у них, второй узел и турель, которую они питают. */
    private Building[] generators;
    private Building hub, relay, arc;
    private int clock;

    public AirdropTests(Rig rig){
        this.rig = rig;
        brain = rig.brain;
        help = new SquadTests(rig);
    }

    public void run(){
        Core.settings.put(Brain.setEnabled, true);
        Core.settings.put(Brain.setRecon, false);
        Core.settings.put(Experience.setDebugXp, -1);
        brain.routes.setExecutor(Runnable::run);
        try{
            behindLines();
            runsOut();
            crawlerSaves();
            crawlerBreaks();
            shared();
            tooEarly();
            noSpider();
            nothingWorthIt();
            deadlyRoad();
            woundedOnTheWay();
            mutedOnTheWay();
            targetsGone();
        }finally{
            brain.muted.clear();
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- карта и приёмы ---

    private void map(Tactic tactic, Cons<Tiles> extra){
        brain.muted.clear();
        copper.clear();
        lead.clear();
        drills.clear();
        rig.map(200, 100, extra);
        help.core();
        help.unlock(tactic);
    }

    /** Генераторы, узел при них и дуга на отлёте: без неё сеть не считалась бы питанием обороны. */
    private void station(float health){
        hub = rig.place(Blocks.powerNodeLarge, 40, 76, Team.sharded);
        relay = rig.place(Blocks.powerNodeLarge, 52, 76, Team.sharded);
        arc = rig.place(Blocks.arc, 63, 76, Team.sharded);
        generators = new Building[]{
            rig.place(Blocks.rtgGenerator, 34, 73, Team.sharded),
            rig.place(Blocks.rtgGenerator, 34, 78, Team.sharded),
            rig.place(Blocks.rtgGenerator, 39, 71, Team.sharded)
        };
        for(Building g : generators){
            Rig.fill(g, Items.thorium);
            hub.configureAny(g.pos());
        }
        hub.configureAny(relay.pos());
        relay.configureAny(arc.pos());
        for(Building b : new Building[]{hub, relay, arc, generators[0], generators[1], generators[2]}){
            b.maxHealth = b.health = health;
        }
    }

    private void tick(){
        if(clock++ % 60 == 0){
            for(Building b : copper) Rig.fill(b, Items.copper);
            for(Building b : lead) Rig.fill(b, Items.lead);
            for(Building b : drills){
                if(b.items != null) b.items.clear();
            }
        }
        help.tick();
    }

    private void ticks(int count){
        for(int i = 0; i < count; i++) tick();
    }

    /** @return сколько тиков прошло, -1 - не дождались */
    private int until(Boolp done, int limit){
        for(int i = 0; i < limit; i++){
            tick();
            if(done.get()) return i;
        }
        return -1;
    }

    private static Airdrop trip(Unit carrier){
        return carrier.controller() instanceof Carrier c ? c.transport().airdrop() : null;
    }

    private static Building goal(Unit carrier){
        return carrier.controller() instanceof Carrier c ? c.transport().goal() : null;
    }

    private Airdrop mission(Unit unit){
        return unit.controller() instanceof Rider r ? r.ride().mission(brain) : null;
    }

    private static boolean enlistable(Unit unit){
        if(unit.controller() instanceof RampantGroundAI g) return g.enlistable();
        return unit.controller() instanceof RampantSuicideAI s && s.enlistable();
    }

    private static boolean onMap(Unit unit){
        return unit.isAdded() && !unit.dead;
    }

    private static boolean gone(Building build){
        return world.build(build.pos()) != build;
    }

    private static Building core(){
        return world.build(10, 10);
    }

    private static String where(Unit unit){
        return "(" + (int)(unit.x / 8f) + "," + (int)(unit.y / 8f) + ")";
    }

    private int stationLost(){
        int n = gone(hub) ? 1 : 0;
        for(Building g : generators){
            if(gone(g)) n++;
        }
        return n;
    }

    private static void real(Unit unit){
        unit.maxHealth = unit.health = unit.type.health;
    }

    private int marks(RaidIntel.Kind kind){
        int n = 0;
        for(RaidIntel.Mark mark : brain.intel(Team.crux).raids.marks){
            if(mark.kind == kind) n++;
        }
        return n;
    }

    /**
     * Обычный рейс без десанта: везут и ставят у ядра, задания пассажир не получает.
     *
     * @return пустая строка, если так и было, иначе что пошло не так
     */
    private String plainTrip(Unit mega, Unit rider){
        if(until(() -> TransportTests.aboard(mega) > 0, 900) < 0) return "не взяли";
        boolean aimed = false;
        int out = -1;
        for(int i = 0; i < 3000 && out < 0; i++){
            tick();
            aimed |= trip(mega) != null;
            if(TransportTests.aboard(mega) == 0) out = i;
        }
        if(aimed) return "носитель взялся за десант";
        if(out < 0) return "не высадили " + where(mega);
        if(mission(rider) != null) return "у высаженного есть задание";
        return rider.dst(core()) < 360f ? "" : "высажен не у ядра " + where(rider);
    }

    // --- главный случай ---

    private void behindLines(){
        //стена поперёк карты с одним проходом под турелями: пешком за неё иначе не попасть
        map(Tactic.airdrop, tiles -> {
            for(int y = 0; y < 100; y++){
                if(y < 30 || y > 40) tiles.getn(100, y).setBlock(Blocks.stoneWall);
            }
        });
        station(600f);
        for(int i = 0; i < 5; i++){
            Building duo = rig.turret(Blocks.duo, 90, 31 + i * 2, Items.copper);
            duo.maxHealth = duo.health = 1e9f;
            copper.add(duo);
        }
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        real(mega);
        Unit spider = help.spawn(UnitTypes.atrax, 170, 34);
        help.spawn(UnitTypes.crawler, 172, 28);

        rig.ok("мега берёт обоих пауков", until(() -> TransportTests.aboard(mega) == 2, 900) >= 0,
            TransportTests.aboard(mega));
        rig.ok("и берётся за десант", until(() -> trip(mega) != null, 900) >= 0);
        Airdrop drop = trip(mega);
        if(drop == null) return;
        int among = 0;
        for(Building g : generators){
            if(drop.targets().contains(g.pos())) among++;
        }
        rig.ok("цели - генераторы и их узел", among == 3 && drop.targets().contains(hub.pos())
            && drop.targets().size == 4, among, drop.targets().size);
        rig.ok("а не турель, не проходной узел и не ядро", !drop.targets().contains(arc.pos())
            && !drop.targets().contains(relay.pos()) && !drop.targets().contains(core().pos()));

        Building[] seen = {null};
        int out = until(() -> {
            if(goal(mega) != null) seen[0] = goal(mega);
            return TransportTests.aboard(mega) == 0;
        }, 3000);
        rig.ok("груз высажен", out >= 0, out, where(mega));
        rig.ok("носитель летел к цели скопления", seen[0] != null && seen[0] != core()
            && seen[0].block != Blocks.coreShard, seen[0] == null ? "никуда" : seen[0].block.name);
        rig.ok("и долетел, не побившись о турели прохода", mega.health > mega.maxHealth * 0.9f, mega.health);
        rig.ok("паук стоит за стеной у электростанции", onMap(spider) && spider.dst(hub) < 20 * tilesize,
            where(spider));
        rig.ok("у паука есть задание", mission(spider) == drop, mission(spider));
        rig.ok("в отряд его не берут и не подбирают", !enlistable(spider)
            && spider.controller() instanceof Rider r && !r.boardable());

        boolean[] enlisted = {false};
        int took = until(() -> {
            if(mission(spider) != null) enlisted[0] |= SquadTests.squadOf(spider) != null;
            return stationLost() == 4;
        }, (int)AirdropRules.missionTicks);
        rig.ok("высаженные разгромили электростанцию", took >= 0, stationLost(), "за тиков", took);
        rig.ok("и всё это время были сами по себе", !enlisted[0]);
        ticks(30);
        rig.ok("целей не осталось - задание кончилось", mission(spider) == null && onMap(spider),
            mission(spider), drop.targets().size);
        rig.ok("паук снова обычный", enlistable(spider));
        float before = spider.dst(core());
        ticks(600);
        rig.ok("и идёт к ядру", spider.dst(core()) < before - 120f, before, spider.dst(core()), where(spider));
    }

    /** Цели не поддаются: задание всё равно не вечно. */
    private void runsOut(){
        map(Tactic.airdrop, null);
        station(1e9f);
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        Unit spider = help.spawn(UnitTypes.atrax, 170, 34);
        if(until(() -> TransportTests.aboard(mega) > 0, 900) < 0 || until(() -> TransportTests.aboard(mega) == 0, 3000) < 0
            || mission(spider) == null){
            rig.ok("десант для проверки срока высажен", false, TransportTests.aboard(mega), where(spider));
            return;
        }
        double landed = state.tick;
        boolean[] aimed = {false};
        ticks(60);
        until(() -> {
            aimed[0] |= spider.controller() instanceof RampantGroundAI g && g.raidTarget() != null;
            return state.tick - landed > AirdropRules.missionTicks - 600;
        }, (int)AirdropRules.missionTicks);
        rig.ok("высаженный бьёт по целям с места", aimed[0]);
        rig.ok("и держится у них до конца срока", mission(spider) != null && spider.dst(hub) < 25 * tilesize,
            where(spider));
        int rest = until(() -> mission(spider) == null, 900);
        double lasted = state.tick - landed;
        rig.ok("по истечении срока задание кончается", rest >= 0 && Math.abs(lasted - AirdropRules.missionTicks) < 90,
            lasted);
        //уцелевшего потом подбирают и везут как всех: за оборону тем же пауком второй раз не летят
        float before = spider.dst(core());
        boolean[] again = {false};
        int home = until(() -> {
            again[0] |= mission(spider) != null;
            return onMap(spider) && spider.dst(core()) < before - 300f;
        }, 9000);
        rig.ok("после срока паук оказывается у ядра, хотя цели стоят", home >= 0 && stationLost() == 0,
            home, before, spider.dst(core()), where(spider));
        rig.ok("второй раз в десант его не отправляют", !again[0]);
    }

    /** У ползуна один взрыв: высаженный не тратит его на первую попавшуюся постройку. */
    private void crawlerSaves(){
        map(Tactic.airdrop, null);
        station(600f);
        help.spawn(UnitTypes.mega, 180, 30);
        Unit crawler = help.spawn(UnitTypes.crawler, 172, 32);
        if(until(() -> mission(crawler) != null, 4000) < 0){
            rig.ok("ползуна для проверки высадили", false, where(crawler));
            return;
        }
        String landed = where(crawler);
        int boom = until(() -> !onMap(crawler), 1800);
        //урон от взрыва ложится уже на следующем тике
        ticks(5);
        boolean hurt = gone(hub) || hub.health < hub.maxHealth;
        for(Building g : generators) hurt |= gone(g) || g.health < g.maxHealth;
        rig.ok("высаженный ползун взрывается у цели десанта, а не у соседней постройки", boom >= 0 && hurt,
            "высадка " + landed, "взрыв " + where(crawler), boom, hub.health);
    }

    /** Стена на дороге к целям: об неё ползун и взрывается, а не стоит перед ней до конца срока. */
    private void crawlerBreaks(){
        map(Tactic.airdrop, null);
        station(600f);
        Seq<Building> walls = new Seq<>();
        for(int x = 31; x <= 44; x++){
            for(int y = 68; y <= 83; y++){
                if(x == 31 || x == 44 || y == 68 || y == 83){
                    walls.add(rig.place(Blocks.copperWall, x, y, Team.sharded));
                }
            }
        }
        help.spawn(UnitTypes.mega, 180, 30);
        Unit crawler = help.spawn(UnitTypes.crawler, 172, 32);
        if(until(() -> mission(crawler) != null, 4000) < 0){
            rig.ok("ползуна перед стеной высадили", false, where(crawler));
            return;
        }
        boolean outside = crawler.x > 44.5f * tilesize;
        String landed = where(crawler);
        int boom = until(() -> !onMap(crawler), 1800);
        ticks(5);
        boolean broke = walls.contains(w -> gone(w) || w.health < w.maxHealth);
        rig.ok("стену на своей дороге ползун подрывает", outside && boom >= 0 && broke,
            "высадка " + landed, "взрыв " + where(crawler), boom, broke);
    }

    /** Два носителя к одному скоплению: десант общий, а значит, общие и дороги. */
    private void shared(){
        map(Tactic.airdrop, null);
        station(1e9f);
        Unit first = help.spawn(UnitTypes.mega, 180, 20), second = help.spawn(UnitTypes.mega, 180, 90);
        Unit a = help.spawn(UnitTypes.atrax, 174, 20), b = help.spawn(UnitTypes.atrax, 174, 90);
        Airdrop[] seen = new Airdrop[2];
        until(() -> {
            if(trip(first) != null) seen[0] = trip(first);
            if(trip(second) != null) seen[1] = trip(second);
            return seen[0] != null && seen[1] != null;
        }, 1500);
        rig.ok("оба носителя взялись за десант", seen[0] != null && seen[1] != null);
        rig.ok("и он у них общий", seen[0] == seen[1] && brain.airdrops.list().size == 1, brain.airdrops.list().size);
        int down = until(() -> mission(a) != null && mission(b) != null, 3000);
        rig.ok("оба паука высажены с одним заданием", down >= 0 && mission(a) == mission(b), down);
    }

    // --- когда десанта быть не должно ---

    private void tooEarly(){
        map(Tactic.transport, null);
        station(1e9f);
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        Unit spider = help.spawn(UnitTypes.atrax, 170, 34);
        String wrong = plainTrip(mega, spider);
        rig.ok("без нужного опыта паука везут к ядру", wrong.isEmpty() && brain.airdrops.list().isEmpty(), wrong);
    }

    private void noSpider(){
        map(Tactic.airdrop, null);
        station(1e9f);
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        Unit dagger = help.spawn(UnitTypes.dagger, 170, 34);
        help.spawn(UnitTypes.dagger, 171, 34);
        String wrong = plainTrip(mega, dagger);
        rig.ok("без пауков на борту десанта нет", wrong.isEmpty() && brain.airdrops.list().isEmpty(), wrong);
    }

    /** Пустые турели и шумные буры - повод для налёта, но не для десанта. */
    private void nothingWorthIt(){
        map(Tactic.airdrop, tiles -> {
            for(int x = 32; x < 56; x++){
                for(int y = 70; y < 80; y++) tiles.getn(x, y).setOverlay(Blocks.oreCopper);
            }
        });
        for(int i = 0; i < 3; i++) rig.place(Blocks.duo, 30 + i * 3, 90, Team.sharded);
        for(int i = 0; i < 10; i++){
            drills.add(rig.place(Blocks.mechanicalDrill, 36 + i % 5 * 3, 72 + i / 5 * 3, Team.sharded));
        }
        ticks(600);
        rig.ok("разведка видит пустые турели и шум",
            marks(RaidIntel.Kind.emptyTurret) == 3 && marks(RaidIntel.Kind.noise) == 10,
            marks(RaidIntel.Kind.emptyTurret), marks(RaidIntel.Kind.noise));
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        Unit spider = help.spawn(UnitTypes.atrax, 170, 34);
        String wrong = plainTrip(mega, spider);
        rig.ok("ради них пауков за оборону не везут", wrong.isEmpty() && brain.airdrops.list().isEmpty(), wrong);
    }

    /** Между носителем и целью сплошная ПВО: не долететь - значит, и не пытаться. */
    private void deadlyRoad(){
        map(Tactic.airdrop, null);
        station(1e9f);
        for(int y = 1; y < 99; y += 3){
            Building flak = rig.turret(Blocks.scatter, 120, y, Items.lead);
            flak.maxHealth = flak.health = 1e9f;
            lead.add(flak);
        }
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        real(mega);
        Unit spider = help.spawn(UnitTypes.atrax, 176, 32);
        if(until(() -> TransportTests.aboard(mega) > 0, 900) < 0){
            rig.ok("паука перед ПВО взяли", false);
            return;
        }
        //пока дорога не посчитана, десант на миг числится за носителем, но курс остаётся прежним
        boolean[] headed = {false};
        int out = until(() -> {
            Building to = goal(mega);
            headed[0] |= to != null && to != core();
            return TransportTests.aboard(mega) == 0;
        }, 2400);
        rig.ok("скопление за ПВО присмотрели", brain.airdrops.list().size == 1, brain.airdrops.list().size);
        rig.ok("но лететь к нему не стали", !headed[0] && trip(mega) == null);
        rig.ok("паука высадили перед зенитками, без задания", out >= 0 && onMap(spider) && spider.x > 120 * tilesize
            && mission(spider) == null, out, where(spider));
        rig.ok("носитель цел", mega.health > mega.maxHealth * 0.9f, mega.health);
    }

    // --- что случается по дороге ---

    private boolean takeOff(Unit mega){
        boolean on = until(() -> trip(mega) != null, 1800) >= 0;
        ticks(60);
        on &= trip(mega) != null && TransportTests.aboard(mega) > 0;
        if(!on) rig.ok("десант для проверки в пути вылетел", false, TransportTests.aboard(mega), where(mega));
        return on;
    }

    private void woundedOnTheWay(){
        map(Tactic.airdrop, null);
        station(1e9f);
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        Unit spider = help.spawn(UnitTypes.atrax, 170, 34);
        if(!takeOff(mega)) return;
        real(mega);
        mega.health = mega.maxHealth * 0.2f;
        int out = until(() -> TransportTests.aboard(mega) == 0, 600);
        rig.ok("подбитый в пути носитель высаживает паука сразу и без задания",
            out >= 0 && out < 300 && onMap(spider) && mission(spider) == null && spider.dst(hub) > 40 * tilesize,
            out, where(spider));
    }

    private void mutedOnTheWay(){
        map(Tactic.airdrop, null);
        station(1e9f);
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        Unit spider = help.spawn(UnitTypes.atrax, 170, 34);
        if(!takeOff(mega)) return;
        brain.muted.add(Tactic.airdrop);
        ticks(30);
        rig.ok("тактику закрыли в пути - летит к ядру", trip(mega) == null && goal(mega) == core(),
            trip(mega), goal(mega));
        int out = until(() -> TransportTests.aboard(mega) == 0, 3000);
        rig.ok("и там высаживает без задания", out >= 0 && onMap(spider) && mission(spider) == null
            && spider.dst(core()) < 360f, out, where(spider));

        //а у уже высаженного задание снимается сразу
        map(Tactic.airdrop, null);
        station(1e9f);
        Unit carrier = help.spawn(UnitTypes.mega, 180, 30);
        Unit landed = help.spawn(UnitTypes.atrax, 170, 34);
        if(until(() -> mission(landed) != null, 4000) < 0){
            rig.ok("десант для проверки выключения высажен", false, TransportTests.aboard(carrier), where(landed));
            return;
        }
        brain.muted.add(Tactic.airdrop);
        ticks(30);
        rig.ok("тактику закрыли после высадки - задание снято", mission(landed) == null && enlistable(landed));
        brain.muted.clear();
    }

    private void targetsGone(){
        map(Tactic.airdrop, null);
        station(1e9f);
        Unit mega = help.spawn(UnitTypes.mega, 180, 30);
        Unit spider = help.spawn(UnitTypes.atrax, 170, 34);
        if(!takeOff(mega)) return;
        Airdrop drop = trip(mega);
        generators[0].kill();
        ticks(30);
        rig.ok("одной цели не стало - десант летит к остальным", trip(mega) == drop && drop.targets().size == 3,
            drop.targets().size);
        generators[1].kill();
        generators[2].kill();
        hub.kill();
        ticks(30);
        rig.ok("не стало всех - летит к ядру", trip(mega) == null && goal(mega) == core(), trip(mega), goal(mega));
        int out = until(() -> TransportTests.aboard(mega) == 0, 3000);
        rig.ok("и паук оказывается там без задания", out >= 0 && onMap(spider) && mission(spider) == null
            && spider.dst(core()) < 360f, out, where(spider));
    }
}
