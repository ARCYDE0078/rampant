package enginetest;

import arc.*;
import arc.func.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.power.*;
import rampant.*;
import rampant.ai.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/** Этап 6в: диверсии - отдельный отряд идёт громить опустевшие турели, питание, подвоз и шумное производство. */
public class RaidTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests help;
    /** Что подпитывать, пока идут тики: турели - патронами, буры - освобождать, чтобы не вставали. */
    private final Seq<Building> loaded = new Seq<>(), drills = new Seq<>();

    public RaidTests(Rig rig){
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
            starving();
            memory();
            emptyTurrets();
            tooEarly();
            notCarried();
            dragsOn();
            split();
            supports();
            suicides();
            refilled();
            unreachable();
            farAway();
            power();
            supportNodes();
            supply();
            quiet();
            air();
            switchedOff();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- карта и приёмы ---

    void map(Tactic tactic){
        map(tactic, 150, null);
    }

    /** Ровная карта: ядро слева внизу, враги появляются справа внизу, цели - вдали от их прямой дороги. */
    void map(Tactic tactic, int width, Cons<Tiles> extra){
        loaded.clear();
        drills.clear();
        rig.map(width, 100, extra);
        help.core();
        help.unlock(tactic);
    }

    /** Три турели без патронов - дыра в обороне. */
    Building[] dry(int x, int y){
        Building[] out = new Building[3];
        for(int i = 0; i < out.length; i++) out[i] = rig.place(Blocks.duo, x + i * 3, y, Team.sharded);
        return out;
    }

    Seq<Unit> horde(Seq<Unit> out, UnitType type, int count){
        for(int i = 0; i < count; i++){
            int n = out.size;
            out.add(help.spawn(type, 126 + n % 4 * 2, 26 + n / 4 * 2));
        }
        return out;
    }

    Seq<Unit> horde(UnitType type, int count){
        return horde(new Seq<>(), type, count);
    }

    void tick(int i){
        if(i % 60 == 0){
            for(Building b : loaded) Rig.fill(b, Items.copper);
            for(Building b : drills){
                if(b.items != null) b.items.clear();
            }
        }
        rig.step(1);
    }

    void run(int ticks){
        for(int i = 0; i < ticks; i++) tick(i);
    }

    Raids.Plan active(){
        for(Raids.Plan plan : brain.squads.raids.plans()){
            if(plan.active()) return plan;
        }
        return null;
    }

    Raids.Plan await(int limit){
        for(int i = 0; i < limit; i++){
            tick(i);
            Raids.Plan plan = active();
            if(plan != null) return plan;
        }
        return null;
    }

    /** Крутит тики и говорит, брались ли хоть раз за налёт, пусть и не начали его. */
    private boolean everAsked(int ticks){
        boolean asked = false;
        for(int i = 0; i < ticks; i++){
            tick(i);
            asked |= brain.squads.raids.plans().size > 0;
        }
        return asked;
    }

    private int raidSquads(){
        return brain.squads.list().count(s -> s.role() == Squad.Role.raid);
    }

    static Seq<Unit> unitsOf(Squad squad){
        Seq<Unit> out = new Seq<>();
        for(Member m : squad.members()) out.add(m.unit());
        return out;
    }

    private static boolean gone(Building build){
        return world.build(build.pos()) != build;
    }

    static int destroyed(Building[] builds){
        int n = 0;
        for(Building b : builds){
            if(gone(b)) n++;
        }
        return n;
    }

    private static boolean targets(Raids.Plan plan, Building build){
        return plan.targets().contains(build.pos());
    }

    private static boolean shootingFromPlace(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.raidTarget() != null;
    }

    private Intel intel(){
        return brain.intel(Team.crux);
    }

    private int marks(RaidIntel.Kind kind){
        int n = 0;
        for(RaidIntel.Mark mark : intel().raids.marks){
            if(mark.kind == kind) n++;
        }
        return n;
    }

    // --- что считать опустевшим ---

    private void starving(){
        map(Tactic.sabotage);
        Building dryDuo = rig.place(Blocks.duo, 60, 80, Team.sharded);
        Building fullDuo = rig.turret(Blocks.duo, 70, 80, Items.copper);
        loaded.add(fullDuo);
        //у водяной турели урона нет вовсе, но с водой она работает: по урону пустоту мерить нельзя
        Building wave = rig.place(Blocks.wave, 80, 80, Team.sharded);
        Building dryWave = rig.place(Blocks.wave, 90, 80, Team.sharded);
        Building darkArc = rig.place(Blocks.arc, 100, 80, Team.sharded);
        Building litArc = rig.place(Blocks.arc, 110, 80, Team.sharded);
        rig.place(Blocks.powerSource, 111, 80, Team.sharded);
        boolean early = false, noticed = false;
        for(int i = 0; i < 400; i++){
            if(i % 30 == 0) wave.liquids.add(Liquids.water, wave.block.liquidCapacity - wave.liquids.get(Liquids.water));
            tick(i);
            if(i == 200){
                noticed = intel().raids.starving(dryDuo.pos());
                early = intel().raids.emptied(dryDuo.pos());
            }
        }
        RaidIntel raids = intel().raids;
        rig.ok("заминку подвоза дырой сразу не считают", noticed && !early, noticed, early);
        rig.ok("турель без патронов пуста", raids.emptied(dryDuo.pos()));
        rig.ok("заряженная - нет", !raids.starving(fullDuo.pos()));
        rig.ok("водяная с водой не пуста, хоть урона у неё нет", !raids.starving(wave.pos()));
        rig.ok("а без воды пуста", raids.emptied(dryWave.pos()));
        rig.ok("электрическая без питания пуста", raids.emptied(darkArc.pos()));
        rig.ok("с питанием - нет", !raids.starving(litArc.pos()), ((Turret.TurretBuild)litArc).potentialEfficiency);

        //под читом патроны не нужны: такая турель стреляет и пустой
        state.rules.teams.get(Team.sharded).cheat = true;
        run(400);
        rig.ok("под читом пустая водяная дырой не считается", !raids.starving(dryWave.pos()));
        state.rules.teams.get(Team.sharded).cheat = false;
    }

    /** Дороги помнят опустевшую турель ещё долго, а при диверсиях - забывают, как только дыра подтвердилась. */
    private void memory(){
        float with = remembered(Tactic.sabotage), without = remembered(Tactic.spread);
        rig.ok("без диверсий дороги ещё обходят опустевшую турель", without > 0f, without);
        rig.ok("с диверсиями про неё сразу забывают", with == 0f, with);
    }

    private float remembered(Tactic tactic){
        map(tactic);
        Building duo = rig.turret(Blocks.duo, 70, 60, Items.copper);
        loaded.add(duo);
        run(240);
        int cell = intel().grid.index(duo.x, duo.y);
        if(!(intel().grid.routeGround[cell] > 0f)) return -1f;
        loaded.clear();
        ItemTurret.ItemTurretBuild turret = (ItemTurret.ItemTurretBuild)duo;
        turret.ammo.clear();
        turret.totalAmmo = 0;
        run(480);
        return intel().grid.routeGround[cell];
    }

    // --- налёт по земле ---

    private void emptyTurrets(){
        map(Tactic.sabotage);
        Building[] empty = dry(30, 74);
        Seq<Unit> units = horde(UnitTypes.dagger, 6);
        Raids.Plan plan = await(900);
        rig.ok("налёт на опустевшие турели начался", plan != null);
        if(plan == null) return;
        Squad squad = plan.squad();
        rig.ok("отряд из шести ушёл целиком", squad.size() == 6 && raidSquads() == 1, squad.size(), raidSquads());
        rig.ok("цели - все три пустые турели",
            plan.targets().size == 3 && targets(plan, empty[0]) && targets(plan, empty[2]), plan.targets().size);
        run(30);
        rig.ok("к целям проложена своя дорога",
            brain.routes.slots().contains(s -> s.raid() && !s.air && s.field() != null));

        boolean fromPlace = false;
        int took = -1;
        for(int i = 0; i < 6000 && took < 0; i++){
            tick(i);
            fromPlace |= units.contains(RaidTests::shootingFromPlace);
            if(active() == null) took = i;
        }
        rig.ok("налётчики расстреливали цель, остановившись", fromPlace);
        rig.ok("все три турели разгромлены", destroyed(empty) == 3, destroyed(empty), "за тиков", took);
        rig.ok("после налёта роль снята и плана нет", brain.squads.raids.plans().isEmpty() && raidSquads() == 0);

        Building core = world.build(10, 10);
        int near = 0;
        for(int i = 0; i < 3600 && near == 0; i++){
            tick(i);
            near = units.count(u -> u.within(core, 200f));
        }
        rig.ok("потом налётчики идут к ядру", near > 0, near);
    }

    /** Та же карта без открытой тактики: сами по себе враги к этим турелям не ходят. */
    private void tooEarly(){
        map(Tactic.spread);
        Building[] empty = dry(30, 74);
        horde(UnitTypes.dagger, 6);
        boolean asked = everAsked(3600);
        rig.ok("без нужного опыта налётов нет", !asked);
        rig.ok("и пустые турели в стороне никто не трогает", destroyed(empty) == 0, destroyed(empty));
    }

    /** Налётчика транспорт не подбирает: унёс бы к ядру. Без налёта тот же мега кинжалы возит. */
    private void notCarried(){
        rig.ok("без налёта мега подбирает кинжалы", carried(Tactic.spread) > 0);
        int took = carried(Tactic.sabotage);
        rig.ok("а налётчиков не трогает", took == 0, took);
    }

    /** @return сколько тиков хоть кто-то из шести кинжалов провёл на борту; -1 - налёт так и не начался */
    private int carried(Tactic tactic){
        map(tactic);
        for(Building b : dry(30, 74)) b.maxHealth = b.health = 1e9f;
        Seq<Unit> units = horde(UnitTypes.dagger, 6);
        if(tactic == Tactic.sabotage){
            if(await(900) == null) return -1;
        }else{
            run(300);
        }
        help.spawn(UnitTypes.mega, 132, 34);
        int took = 0;
        for(int i = 0; i < 1500; i++){
            tick(i);
            if(tactic == Tactic.sabotage && active() == null) break;
            if(units.contains(u -> !u.isAdded())) took++;
        }
        return took;
    }

    /** Цели не поддаются - налёт не длится вечно, и туда же сразу не возвращаются. */
    private void dragsOn(){
        map(Tactic.sabotage);
        for(Building b : dry(30, 74)) b.maxHealth = b.health = 1e9f;
        horde(UnitTypes.dagger, 6);
        if(await(900) == null){
            rig.ok("налёт для проверки срока начался", false);
            return;
        }
        int lasted = 0;
        while(active() != null && lasted < RaidRules.maxActiveTicks + 600) tick(lasted++);
        rig.ok("затянувшийся налёт сворачивают в срок", lasted >= RaidRules.minActiveTicks - 30
            && lasted <= RaidRules.maxActiveTicks + 30 && raidSquads() == 0, lasted);
        rig.ok("и к тем же целям сразу не возвращаются", !everAsked((int)RaidRules.cooldownTicks + 600));
    }

    private void split(){
        map(Tactic.sabotage);
        dry(30, 74);
        Seq<Unit> units = new Seq<>();
        horde(units, UnitTypes.fortress, 10);
        horde(units, UnitTypes.dagger, 5);
        Raids.Plan plan = await(900);
        rig.ok("от большого отряда отделяются налётчики", plan != null);
        if(plan == null) return;
        Seq<Unit> raiders = unitsOf(plan.squad());
        Seq<Unit> rest = units.select(u -> !raiders.contains(u));
        rig.ok("в налёт ушла треть: пятеро из пятнадцати", raiders.size == 5 && rest.size == 10, raiders.size, rest.size);
        rig.ok("и это самые быстрые - кинжалы", !raiders.contains(u -> u.type != UnitTypes.dagger));
        rig.ok("остальные - без роли", !rest.contains(u -> {
            Squad s = SquadTests.squadOf(u);
            return s != null && s.role() != Squad.Role.none;
        }));
        boolean merged = false;
        float north = 0f, southRest = 0f;
        for(int i = 0; i < 1800; i++){
            tick(i);
            if(active() == null) break;
            merged |= SquadTests.squadOf(raiders.first()) == SquadTests.squadOf(rest.first());
            for(Unit u : raiders) north = Math.max(north, u.y / tilesize);
            for(Unit u : rest) southRest = Math.max(southRest, u.y / tilesize);
        }
        rig.ok("налётчики ушли на север к целям", north > 62f, north);
        rig.ok("а основные силы - нет", southRest < 52f, southRest);
        rig.ok("обратно половины не слились", !merged);
    }

    private void supports(){
        map(Tactic.sabotage);
        dry(30, 74);
        Seq<Unit> units = new Seq<>();
        horde(units, UnitTypes.dagger, 4);
        horde(units, UnitTypes.pulsar, 1);
        Raids.Plan plan = await(900);
        rig.ok("маленький отряд с саппортом уходит весь",
            plan != null && plan.squad().size() == 5, plan == null ? 0 : plan.squad().size());

        map(Tactic.sabotage);
        dry(30, 74);
        units = new Seq<>();
        horde(units, UnitTypes.mace, 12);
        horde(units, UnitTypes.pulsar, 2);
        plan = await(900);
        if(plan == null){
            rig.ok("налёт большого отряда с саппортами начался", false);
            return;
        }
        Seq<Unit> raiders = unitsOf(plan.squad());
        Seq<Unit> guarded = new Seq<>();
        for(Unit u : units){
            if(u.controller() instanceof SquadMember m && m.member().anchor() != null) guarded.add(m.member().anchor());
        }
        rig.ok("саппорты большого отряда остаются с основными силами",
            raiders.size < units.size && !raiders.contains(u -> u.type == UnitTypes.pulsar), raiders.size);
        rig.ok("и тех, кого они опекают, у них не забирают", !guarded.isEmpty() && !guarded.contains(raiders::contains),
            guarded.size);
        fastCharge();
    }

    /** Опекаемый к тому же быстрее всех - по скорости он ушёл бы в налёт первым. */
    private void fastCharge(){
        map(Tactic.sabotage);
        dry(30, 74);
        Seq<Unit> units = new Seq<>();
        horde(units, UnitTypes.mace, 11);
        horde(units, UnitTypes.stell, 1);
        horde(units, UnitTypes.pulsar, 1);
        Unit tank = units.find(u -> u.type == UnitTypes.stell);
        Unit healer = units.find(u -> u.type == UnitTypes.pulsar);
        Raids.Plan plan = await(900);
        if(plan == null){
            rig.ok("налёт для проверки быстрого опекаемого начался", false);
            return;
        }
        Seq<Unit> raiders = unitsOf(plan.squad());
        rig.ok("саппорт опекает танк - самого крепкого и быстрого в отряде", SquadTests.anchorOf(healer) == tank,
            SquadTests.anchorOf(healer));
        rig.ok("и танк остаётся с ним, а в налёт идут булавы", !raiders.contains(tank)
            && raiders.size >= RaidRules.minRaiders && !raiders.contains(u -> u.type != UnitTypes.mace)
            && SquadTests.squadOf(tank) == SquadTests.squadOf(healer), raiders.size);
    }

    private void suicides(){
        map(Tactic.sabotage);
        dry(30, 74);
        horde(UnitTypes.crawler, 6);
        rig.ok("одни ползуны в налёт не ходят", !everAsked(900));

        map(Tactic.sabotage);
        dry(30, 74);
        Seq<Unit> units = new Seq<>();
        horde(units, UnitTypes.crawler, 3);
        horde(units, UnitTypes.dagger, 3);
        Raids.Plan plan = await(900);
        rig.ok("а с горсткой бойцов идут заодно",
            plan != null && plan.squad().size() == 6, plan == null ? 0 : plan.squad().size());
    }

    private void refilled(){
        map(Tactic.sabotage);
        Building[] empty = dry(30, 74);
        horde(UnitTypes.dagger, 6);
        if(await(900) == null){
            rig.ok("налёт для проверки подвоза начался", false);
            return;
        }
        for(Building b : empty){
            b.maxHealth = b.health = 1e9f;
            loaded.add(b);
        }
        run(120);
        rig.ok("турелям подвезли патроны - налёт отменён", brain.squads.raids.plans().isEmpty() && raidSquads() == 0);
    }

    private void unreachable(){
        map(Tactic.sabotage, 150, tiles -> {
            //глухая коробка вокруг турелей
            for(int x = 24; x <= 44; x++){
                for(int y = 66; y <= 84; y++){
                    if(x == 24 || x == 44 || y == 66 || y == 84) tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            }
        });
        dry(30, 74);
        Seq<Unit> units = horde(UnitTypes.dagger, 6);
        boolean asked = everAsked(900);
        rig.ok("до целей в глухой коробке дорогу считали", asked);
        rig.ok("и налёт не начали", active() == null && raidSquads() == 0
            && units.count(u -> SquadTests.squadOf(u) == SquadTests.squadOf(units.first())) == units.size);
        run(60);
        rig.ok("плана после этого не осталось", brain.squads.raids.plans().isEmpty());
        rig.ok("и к тому же месту долго не возвращаются", !everAsked(1200));
    }

    /** Дойти можно, но только в обход через всю карту: такой крюк не окупается. */
    private void farAway(){
        map(Tactic.sabotage, 240, tiles -> {
            for(int x = 4; x < 240; x++){
                for(int y = 56; y < 60; y++) tiles.getn(x, y).setBlock(Blocks.stoneWall);
            }
        });
        dry(200, 70);
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < 6; i++) units.add(help.spawn(UnitTypes.dagger, 62 + i % 3 * 2, 24 + i / 3 * 2));
        boolean asked = everAsked(900);
        rig.ok("дорогу в далёкий обход считали", asked);
        rig.ok("и отвергли: крюк слишком велик", active() == null && raidSquads() == 0);
    }

    private void power(){
        map(Tactic.sabotage);
        //узел у генераторов и второй на полпути: турель далеко, чтобы её огонь не мешал налёту
        Building hub = rig.place(Blocks.powerNodeLarge, 40, 76, Team.sharded);
        Building relay = rig.place(Blocks.powerNodeLarge, 52, 76, Team.sharded);
        Building arc = rig.place(Blocks.arc, 63, 76, Team.sharded);
        Building[] generators = {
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
            b.maxHealth = b.health = 600f;
        }
        run(60);
        rig.ok("сеть собрана: турель запитана от генераторов", hub.power.links.size == 4 && relay.power.links.size == 2
            && arc.power.graph == generators[0].power.graph && arc.power.status > 0.5f,
            hub.power.links.size, relay.power.links.size, arc.power.status);
        rig.ok("питание обороны в целях", marks(RaidIntel.Kind.power) >= 4, marks(RaidIntel.Kind.power));

        horde(UnitTypes.mace, 6);
        Raids.Plan plan = await(900);
        rig.ok("налёт на питание обороны начался", plan != null);
        if(plan == null) return;
        int among = 0;
        for(Building g : generators){
            if(targets(plan, g)) among++;
        }
        rig.ok("цели - генераторы и узел, а не сама турель",
            among == 3 && targets(plan, hub) && !targets(plan, arc), among, plan.targets().size);
        for(int i = 0; i < 6000 && active() != null; i++) tick(i);
        rig.ok("генераторы разгромлены", destroyed(generators) == 3, destroyed(generators));
        run(400);
        rig.ok("турель осталась без питания", gone(arc) || intel().raids.emptied(arc.pos()));
    }

    /**
     * Узел с ремонтом и ускорением вдали от всяких турелей. Двух генераторов самих по себе на налёт мало
     * (сеть не питает оборону), так что всё решают блоки поддержки.
     */
    private Building[] supportGrid(boolean powered, Block... supports){
        map(Tactic.sabotage);
        Building hub = rig.place(Blocks.powerNodeLarge, 44, 76, Team.sharded);
        Seq<Building> out = Seq.with(hub);
        for(int i = 0; i < supports.length; i++){
            Building support = rig.place(supports[i], 49, 74 + i * 4, Team.sharded);
            hub.configureAny(support.pos());
            out.add(support);
        }
        if(powered){
            for(int i = 0; i < 2; i++){
                Building generator = rig.place(Blocks.rtgGenerator, 39, 73 + i * 5, Team.sharded);
                Rig.fill(generator, Items.thorium);
                hub.configureAny(generator.pos());
            }
        }
        for(Building b : out) b.maxHealth = b.health = 600f;
        run(90);
        return out.toArray(Building.class);
    }

    private float markAt(Building build){
        for(RaidIntel.Mark mark : intel().raids.marks){
            if(mark.pos == build.pos()) return mark.value;
        }
        return 0f;
    }

    private void supportNodes(){
        Building[] bare = supportGrid(true);
        rig.ok("простой узел вне сети обороны - не цель", markAt(bare[0]) == 0f, markAt(bare[0]));
        horde(UnitTypes.mace, 6);
        rig.ok("и налёта на такую сеть нет", await(900) == null);

        Building[] dead = supportGrid(false, Blocks.mendProjector);
        rig.ok("узел без энергии - не цель: поддержка и так стоит", markAt(dead[0]) == 0f, markAt(dead[0]));

        Building[] one = supportGrid(true, Blocks.mendProjector);
        float mend = markAt(one[0]);
        rig.ok("узел, от которого работает ремонтный проектор, - цель",
            Math.abs(mend - RaidRules.powerNode(false, 1)) < 0.01f, mend, one[1].power.status);
        Building[] other = supportGrid(true, Blocks.shockwaveTower);
        rig.ok("то же с волновой башней", markAt(other[0]) >= RaidRules.minValue, markAt(other[0]));

        Building[] two = supportGrid(true, Blocks.mendProjector, Blocks.overdriveProjector);
        float both = markAt(two[0]);
        rig.ok("с ремонтом и ускорением узел ещё ценнее",
            Math.abs(both - RaidRules.powerNode(false, 2)) < 0.01f && both > mend, both);
        horde(UnitTypes.mace, 6);
        Raids.Plan plan = await(900);
        rig.ok("и на него идут налётом", plan != null && targets(plan, two[0]),
            plan == null ? "-" : plan.targets().size);
        if(plan == null) return;
        for(int i = 0; i < 6000 && active() != null; i++) tick(i);
        rig.ok("узел разгромлен - ремонт с ускорением встали",
            gone(two[0]) && (gone(two[1]) || two[1].power.status < 0.01f)
            && (gone(two[2]) || two[2].power.status < 0.01f));
    }

    private void supply(){
        map(Tactic.sabotage, 150, tiles -> {
            for(int x = 32; x < 48; x++){
                for(int y = 72; y < 78; y++) tiles.getn(x, y).setOverlay(Blocks.oreCopper);
            }
        });
        //турель далеко в стороне: она нужна только чтобы медь считалась боеприпасом
        Building duo = rig.turret(Blocks.duo, 140, 92, Items.copper);
        loaded.add(duo);
        Building[] mine = new Building[4];
        for(int i = 0; i < mine.length; i++){
            mine[i] = rig.place(Blocks.mechanicalDrill, 34 + i * 3, 74, Team.sharded);
            drills.add(mine[i]);
        }
        horde(UnitTypes.dagger, 6);
        Raids.Plan plan = await(900);
        rig.ok("буры, кормящие турели, - это подвоз", marks(RaidIntel.Kind.supply) == 4, marks(RaidIntel.Kind.supply));
        rig.ok("налёт на подвоз начался", plan != null);
        if(plan == null) return;
        int among = 0;
        for(Building b : mine){
            if(targets(plan, b)) among++;
        }
        rig.ok("цели - эти буры", among == 4 && !targets(plan, duo), among);
        for(int i = 0; i < 6000 && active() != null; i++) tick(i);
        rig.ok("буры разгромлены", destroyed(mine) == 4, destroyed(mine));
    }

    /** Без турелей на меди те же буры - просто шум: пары мало, а целая ферма - уже повод. */
    private void quiet(){
        Cons<Tiles> ore = tiles -> {
            for(int x = 32; x < 56; x++){
                for(int y = 70; y < 80; y++) tiles.getn(x, y).setOverlay(Blocks.oreCopper);
            }
        };
        map(Tactic.sabotage, 150, ore);
        for(int i = 0; i < 2; i++) drills.add(rig.place(Blocks.mechanicalDrill, 34 + i * 3, 74, Team.sharded));
        horde(UnitTypes.dagger, 6);
        boolean asked = everAsked(900);
        rig.ok("ради пары буров в налёт не идут", !asked && marks(RaidIntel.Kind.noise) == 2, marks(RaidIntel.Kind.noise));

        map(Tactic.sabotage, 150, ore);
        for(int i = 0; i < 10; i++){
            drills.add(rig.place(Blocks.mechanicalDrill, 36 + i % 5 * 3, 72 + i / 5 * 3, Team.sharded));
        }
        horde(UnitTypes.dagger, 6);
        Raids.Plan plan = await(900);
        rig.ok("а на шум целой фермы идут", plan != null && plan.targets().size >= 8,
            plan == null ? 0 : plan.targets().size);
    }

    private void air(){
        map(Tactic.sabotage);
        Building[] empty = dry(30, 74);
        Seq<Unit> units = horde(UnitTypes.flare, 6);
        Raids.Plan plan = await(900);
        rig.ok("авиация тоже ходит в налёты", plan != null && plan.air);
        if(plan == null) return;
        run(30);
        rig.ok("у неё своя воздушная дорога",
            brain.routes.slots().contains(s -> s.raid() && s.air && s.field() != null));
        rig.ok("и летуны идут по ней", units.contains(u -> u.controller() instanceof RampantFlyingAI f
            && f.routeSlot() != null && f.routeSlot().raid()));
        int took = -1;
        for(int i = 0; i < 4000 && took < 0; i++){
            tick(i);
            if(active() == null) took = i;
        }
        rig.ok("цели разгромлены с воздуха", destroyed(empty) == 3, destroyed(empty), "за тиков", took);
        rig.ok("налёт закрыт", brain.squads.raids.plans().isEmpty() && raidSquads() == 0);
    }

    private void switchedOff(){
        map(Tactic.sabotage);
        dry(30, 74);
        horde(UnitTypes.dagger, 6);
        if(await(900) == null){
            rig.ok("налёт для проверки выключения начался", false);
            return;
        }
        help.unlock(Tactic.spread);
        run(20);
        rig.ok("тактику закрыли - роли сняты", brain.squads.raids.plans().isEmpty() && raidSquads() == 0);

        map(Tactic.sabotage);
        dry(30, 74);
        Seq<Unit> units = horde(UnitTypes.dagger, 6);
        if(await(900) == null){
            rig.ok("налёт для проверки настройки начался", false);
            return;
        }
        Core.settings.put(Brain.setEnabled, false);
        run(5);
        //сами контроллеры остаются на юнитах: без открытых тактик они ведут себя как штатные
        rig.ok("весь ИИ выключили - налётов и отрядов нет",
            brain.squads.raids.plans().isEmpty() && brain.squads.list().isEmpty()
                && !units.contains(u -> SquadTests.squadOf(u) != null),
            brain.squads.raids.plans().size, brain.squads.list().size);
        Core.settings.put(Brain.setEnabled, true);

        map(Tactic.sabotage);
        dry(30, 74);
        horde(UnitTypes.dagger, 6);
        Raids.Plan plan = await(900);
        if(plan == null){
            rig.ok("налёт для проверки гибели начался", false);
            return;
        }
        for(Unit u : unitsOf(plan.squad())) u.remove();
        run(30);
        rig.ok("налётчиков перебили - план убран", brain.squads.raids.plans().isEmpty());
    }
}
