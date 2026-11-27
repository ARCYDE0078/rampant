package enginetest;

import arc.*;
import arc.func.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.bullet.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.ai.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Этап 6г: перед тяжёлым залпом крепкие ждут, пока его примут на себя дешёвые.
 * «Крепкий» здесь чаще всего обычный кинжал с запасом maxHealth: тип тот же, что у приманок, поэтому
 * строй из 6б не вмешивается и разница с контролем - только от приманок.
 */
public class BaitTests{
    /** Запас на деле: по нему видно, в кого попали, а луч Предвестника в первом же и застревает. */
    private static final float toughHealth = 1_000_000f;
    private static final float strongHealth = 900f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests help;
    private final Seq<Building> turrets = new Seq<>();
    private final Seq<Item> ammo = new Seq<>();
    private int ticks;

    public BaitTests(Rig rig){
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
            vanillaList();
            absorbs();
            control();
            realWave();
            noBaits();
            walkingAway();
            busyRoles();
            baitsGone();
            penned();
            window();
            otherFire();
            corridor();
            giant();
            titan();
            unpowered();
            unseen();
            switchedOff();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
            Core.settings.put(Brain.setRecon, false);
        }
    }

    // --- приёмы ---

    private void begin(Tactic tactic, Cons<Tiles> extra){
        rig.map(200, 80, extra);
        turrets.clear();
        ammo.clear();
        ticks = 0;
        help.core();
        help.unlock(tactic);
        Mathf.rand.setSeed(12345);
    }

    private Turret.TurretBuild gun(Block block, int x, int y, Item item){
        Building build = rig.turret(block, x, y, item);
        build.maxHealth = build.health = 1e9f;
        turrets.add(build);
        ammo.add(item);
        return (Turret.TurretBuild)build;
    }

    private void power(int x, int y){
        Building source = rig.place(Blocks.powerSource, x, y, Team.sharded);
        source.maxHealth = source.health = 1e9f;
    }

    private Turret.TurretBuild foreshadow(){
        Turret.TurretBuild build = gun(Blocks.foreshadow, 60, 40, Items.surgeAlloy);
        power(58, 40);
        return build;
    }

    private Unit spawn(UnitType type, int tx, int ty){
        Unit unit = help.spawn(type, tx, ty);
        unit.maxHealth = type.health;
        unit.health = toughHealth;
        return unit;
    }

    private Seq<Unit> strong(int x, int... rows){
        Seq<Unit> units = new Seq<>();
        for(int y : rows){
            Unit unit = spawn(UnitTypes.dagger, x, y);
            unit.maxHealth = strongHealth;
            units.add(unit);
        }
        return units;
    }

    private Seq<Unit> cheap(int x, int... rows){
        Seq<Unit> units = new Seq<>();
        for(int y : rows) units.add(spawn(UnitTypes.dagger, x, y));
        return units;
    }

    /**
     * Загон в стороне: дешёвые в нём идут на турель только на словах. Стоит дальше радиуса вступления
     * в отряд, чтобы его жильцов не ждали на сборе, но ближе досягаемости турели плюс drawMargin.
     */
    private static void pen(Tiles tiles){
        for(int x = 127; x <= 133; x++){
            for(int y = 70; y <= 76; y++){
                if(x == 127 || x == 133 || y == 70 || y == 76) tiles.getn(x, y).setBlock(Blocks.stoneWall);
            }
        }
    }

    private Seq<Unit> prisoners(){
        Seq<Unit> units = new Seq<>();
        for(int x = 129; x <= 131; x++) units.add(spawn(UnitTypes.dagger, x, 73));
        return units;
    }

    /** Такой же загон, но много дальше досягаемости турели плюс drawMargin. */
    private static void farPen(Tiles tiles){
        for(int x = 181; x <= 187; x++){
            for(int y = 70; y <= 76; y++){
                if(x == 181 || x == 187 || y == 70 || y == 76) tiles.getn(x, y).setBlock(Blocks.stoneWall);
            }
        }
    }

    private void tick(){
        if(ticks++ % 60 == 0){
            for(int i = 0; i < turrets.size; i++){
                Building turret = turrets.get(i);
                Rig.fill(turret, ammo.get(i));
                //без водорода Титан не стреляет и угрозой не считается
                if(turret.block == Blocks.titan) turret.liquids.add(Liquids.hydrogen, 30f - turret.liquids.get(Liquids.hydrogen));
            }
        }
        rig.step(1);
        //ванильный поиск пути считается в своём потоке: без паузы он не поспевает за тиками
        try{
            Thread.sleep(1);
        }catch(InterruptedException e){
            throw new RuntimeException(e);
        }
    }

    private static boolean baiting(Unit unit){
        return unit.controller() instanceof RampantGroundAI ai && ai.baiting();
    }

    private static boolean fallingBack(Unit unit){
        return unit.controller() instanceof RampantGroundAI ai && ai.fallingBack();
    }

    private static boolean inside(Unit unit, Turret.TurretBuild gun){
        return unit.within(gun, gun.range() + unit.hitSize / 2f);
    }

    /** Что случилось за прогон мимо одной тяжёлой турели. */
    private static class Run{
        /** Тики ожидания по всем наблюдаемым и самое долгое у одного. */
        int waited, longest, shots, shotsBeforeEntry = -1, enteredAt = -1, firstShotAt = -1;
        boolean stuck;
        /** Кому досталось первое попадание: true - крепкому, false - дешёвому, null - никому. */
        Boolean strongHit;
        final IntIntMap each = new IntIntMap();

        @Override
        public String toString(){
            return "ждали " + waited + " (самый терпеливый " + longest + "), выстрелов " + shots
                + ", первый на " + firstShotAt + ", крепкий вошёл на " + enteredAt + " после выстрелов "
                + shotsBeforeEntry + ", первое попадание в крепкого: " + strongHit;
        }
    }

    /**
     * Крутит бой, пока все крепкие не окажутся под турелью (и ещё tail тиков) или не выйдет время.
     *
     * @param before что делать перед каждым тиком (может быть null)
     */
    private Run watch(Turret.TurretBuild gun, Seq<Unit> strong, Seq<Unit> cheap, int limit, int tail, Runnable before){
        Run run = new Run();
        float counter = gun.reloadCounter;
        IntSet entered = new IntSet();
        int left = tail;
        for(int t = 0; t < limit && left > 0; t++){
            if(before != null) before.run();
            tick();
            //после выстрела счётчик перезарядки падает почти в ноль
            if(gun.reloadCounter < counter - 10f && before == null){
                run.shots++;
                if(run.firstShotAt < 0) run.firstShotAt = t;
            }
            counter = gun.reloadCounter;
            if(run.strongHit == null){
                for(Unit u : cheap){
                    if(u.health < toughHealth) run.strongHit = false;
                }
                for(Unit u : strong){
                    if(u.health < toughHealth) run.strongHit = true;
                }
            }
            for(Unit u : strong){
                if(baiting(u)){
                    run.waited++;
                    int mine = run.each.get(u.id, 0) + 1;
                    run.each.put(u.id, mine);
                    run.longest = Math.max(run.longest, mine);
                }
                run.stuck |= fallingBack(u);
                if(inside(u, gun) && entered.add(u.id) && run.enteredAt < 0){
                    run.enteredAt = t;
                    run.shotsBeforeEntry = run.shots;
                }
            }
            if(entered.size == strong.size) left--;
        }
        return run;
    }

    private static boolean allInside(Seq<Unit> units, Turret.TurretBuild gun){
        for(Unit u : units){
            if(!inside(u, gun)) return false;
        }
        return true;
    }

    // --- проверки ---

    /** Какие из ванильных турелей и с какими патронами считаются тяжёлыми. */
    private void vanillaList(){
        ObjectSet<Block> heavy = new ObjectSet<>();
        StringBuilder list = new StringBuilder();
        for(Block block : content.blocks()){
            if(!(block instanceof Turret turret)) continue;
            Seq<BulletType> bullets = new Seq<>();
            if(turret instanceof ItemTurret t) t.ammoTypes.values().toSeq().each(bullets::add);
            if(turret instanceof LiquidTurret t) t.ammoTypes.values().toSeq().each(bullets::add);
            if(turret instanceof PowerTurret t) bullets.add(t.shootType);
            for(BulletType bullet : bullets){
                float volley = Intel.volley(turret, bullet);
                if(BaitRules.heavy(volley, turret.reload, turret.range + bullet.rangeChange)){
                    heavy.add(turret);
                    list.append(' ').append(turret.name).append(':').append(Mathf.round(volley));
                }
            }
        }
        rig.ok("приманки: список тяжёлых", true, list);
        rig.ok("приманки: Предвестник и Титан тяжёлые",
            heavy.contains(Blocks.foreshadow) && heavy.contains(Blocks.titan));
        Block[] light = {Blocks.duo, Blocks.hail, Blocks.salvo, Blocks.lancer, Blocks.ripple, Blocks.cyclone,
            Blocks.spectre, Blocks.meltdown, Blocks.scathe, Blocks.malign};
        for(Block block : light){
            rig.ok("приманки: " + block.name + " не тяжёлая", !heavy.contains(block));
        }
        Turret smite = (Turret)Blocks.smite;
        BulletType surge = ((ItemTurret)smite).ammoTypes.get(Items.surgeAlloy);
        float volley = Intel.volley(smite, surge), one = surge.damage + surge.splashDamage;
        //пять стволов по два снаряда спиралью; shots самой связки паттернов при этом равен единице
        rig.ok("приманки: залп составной стрельбы считается весь (у смайта 10 снарядов)",
            Mathf.equal(volley, one * 10f, 0.1f), volley, one);
    }

    private void absorbs(){
        begin(Tactic.bait, null);
        Turret.TurretBuild gun = foreshadow();
        Seq<Unit> strong = strong(136, 38, 42);
        Seq<Unit> cheap = cheap(146, 37, 40, 43);
        Run run = watch(gun, strong, cheap, 2500, 60, null);
        rig.ok("приманки: турель на примете", brain.squads.baits.posts() == 1, brain.squads.baits.posts());
        rig.ok("приманки: крепкие переждали у края", run.waited > 0, run);
        rig.ok("приманки: первый залп достался дешёвому", Boolean.FALSE.equals(run.strongHit), run);
        rig.ok("приманки: крепкий зашёл уже после залпа", run.shotsBeforeEntry >= 1, run);
        //перезарядка Предвестника 200 тиков: опоздай крепкий в окно, он ждал бы следующего залпа
        rig.ok("приманки: и в ту же перезарядку",
            run.enteredAt >= 0 && run.enteredAt - run.firstShotAt < 200, run);
        rig.ok("приманки: все крепкие в итоге прошли дальше", allInside(strong, gun), run);
        rig.ok("приманки: ожидание не сочли застреванием", !run.stuck);
        rig.ok("приманки: дольше терпения никто не ждал", run.longest <= BaitRules.maxWait + 1, run);
    }

    /** То же самое без открытой тактики: крепкие идут первыми и первыми получают. */
    private void control(){
        begin(Tactic.sabotage, null);
        Turret.TurretBuild gun = foreshadow();
        Seq<Unit> strong = strong(136, 38, 42);
        Seq<Unit> cheap = cheap(146, 37, 40, 43);
        Run run = watch(gun, strong, cheap, 2500, 60, null);
        rig.ok("приманки: без тактики никто не ждёт", run.waited == 0 && brain.squads.baits.posts() == 0, run);
        rig.ok("приманки: без тактики первый залп получает крепкий", Boolean.TRUE.equals(run.strongHit), run);
    }

    private void realWave(){
        begin(Tactic.bait, null);
        Turret.TurretBuild gun = foreshadow();
        Seq<Unit> strong = new Seq<>(), cheap = cheap(146, 36, 40, 44);
        strong.add(spawn(UnitTypes.fortress, 136, 38), spawn(UnitTypes.fortress, 136, 43));
        Run run = watch(gun, strong, cheap, 3000, 60, null);
        rig.ok("приманки: настоящие крепости с кинжалами - залп в кинжала", Boolean.FALSE.equals(run.strongHit), run);
        rig.ok("приманки: крепости не застряли и дошли", !run.stuck && allInside(strong, gun), run);
    }

    private void noBaits(){
        begin(Tactic.bait, null);
        Turret.TurretBuild gun = foreshadow();
        Seq<Unit> strong = strong(136, 36, 39, 42, 45);
        Run run = watch(gun, strong, new Seq<>(), 2000, 30, null);
        rig.ok("приманки: без дешёвых не ждут", run.waited == 0, run);
        rig.ok("приманки: и спокойно заходят", run.enteredAt >= 0, run);

        begin(Tactic.bait, BaitTests::pen);
        gun = foreshadow();
        strong = strong(136, 38, 42);
        Seq<Unit> two = prisoners();
        two.pop().remove();
        run = watch(gun, strong, two, 1500, 30, null);
        rig.ok("приманки: двух дешёвых мало", run.waited == 0, run);

        begin(Tactic.bait, BaitTests::farPen);
        gun = foreshadow();
        strong = strong(136, 38, 42);
        for(int x = 183; x <= 185; x++) spawn(UnitTypes.dagger, x, 73);
        run = watch(gun, strong, new Seq<>(), 1500, 30, null);
        rig.ok("приманки: дешёвые где-то вдали не в счёт", run.waited == 0, run);
    }

    /** Тот, кто стоит в полосе ожидания, но уходит от турели, под неё не зайдёт и ждать ему нечего. */
    private void walkingAway(){
        begin(Tactic.bait, BaitTests::pen);
        gun(Blocks.foreshadow, 190, 40, Items.surgeAlloy);
        power(188, 40);
        Seq<Unit> strong = strong(126, 38, 42);
        //в самом начале полосы: первые тики юнит идёт ванильным умом и успевает отойти на десяток единиц
        for(Unit u : strong) u.set(190 * tilesize - 511f, u.y);
        prisoners();
        boolean waited = false;
        for(int t = 0; t < 200; t++){
            tick();
            for(Unit u : strong) waited |= baiting(u);
        }
        rig.ok("приманки: уходящий от турели не ждёт",
            !waited && brain.squads.baits.posts() == 1, waited, brain.squads.baits.posts());
    }

    /** Отвлекающим и налётчикам положено своё дело: ждать они не должны. */
    private void busyRoles(){
        for(Squad.Role role : new Squad.Role[]{Squad.Role.decoy, Squad.Role.raid}){
            begin(Tactic.bait, BaitTests::pen);
            Turret.TurretBuild gun = foreshadow();
            Seq<Unit> strong = strong(136, 38, 42);
            Run run = watch(gun, strong, prisoners(), 1500, 30, () -> {
                for(Unit u : strong){
                    Squad squad = SquadTests.squadOf(u);
                    //роли раздают клещи и налёты, а для них нужны отряды побольше этих двоих
                    if(squad != null) arc.util.Reflect.set(Squad.class, squad, "role", role);
                }
            });
            rig.ok("приманки: отряд с ролью " + role + " не ждёт", run.waited == 0 && run.enteredAt >= 0, run);
        }
    }

    private void baitsGone(){
        begin(Tactic.bait, BaitTests::pen);
        Turret.TurretBuild gun = foreshadow();
        Seq<Unit> strong = strong(136, 38, 42);
        Seq<Unit> cheap = prisoners();
        int started = -1;
        for(int t = 0; t < 1000 && started < 0; t++){
            tick();
            if(baiting(strong.first())) started = t;
        }
        rig.ok("приманки: пока дешёвые есть - ждут", started >= 0, started);
        for(Unit u : cheap) u.remove();
        for(int t = 0; t < 40; t++) tick();
        rig.ok("приманки: не стало дешёвых - перестали ждать", !baiting(strong.first()));
    }

    /** Приманки никуда не идут: терпение кончается, и крепкие заходят сами. */
    private void penned(){
        begin(Tactic.bait, BaitTests::pen);
        Turret.TurretBuild gun = foreshadow();
        Seq<Unit> strong = strong(136, 38, 42);
        Run run = watch(gun, strong, prisoners(), 2500, 30, null);
        rig.ok("приманки: ждут всё отпущенное время",
            run.longest >= BaitRules.maxWait - 30f && run.longest <= BaitRules.maxWait + 1f, run);
        rig.ok("приманки: потом идут сами", allInside(strong, gun), run);
        rig.ok("приманки: долгое ожидание не сочли застреванием", !run.stuck);
    }

    private void window(){
        begin(Tactic.bait, BaitTests::pen);
        Turret.TurretBuild gun = foreshadow();
        Seq<Unit> strong = strong(136, 38, 42);
        Seq<Unit> cheap = prisoners();
        //турель, будто бы всё время только что выстрелившая
        Turret.TurretBuild held = gun;
        Run run = watch(gun, strong, cheap, 1500, 30, () -> held.reloadCounter = 0f);
        rig.ok("приманки: пока турель перезаряжается - не ждут", run.waited == 0, run);
        rig.ok("приманки: и идут в окно", run.enteredAt >= 0, run);
    }

    /** Под обычными турелями стоять нельзя, даже если впереди тяжёлая. */
    private void otherFire(){
        begin(Tactic.bait, BaitTests::pen);
        Turret.TurretBuild gun = foreshadow();
        //на всю ширину карты: от пары турелей посередине отряд просто уходит в обход
        for(int y = 4; y <= 68; y += 8) gun(Blocks.duo, 124, y, Items.copper);
        Seq<Unit> strong = strong(138, 38, 42);
        Run run = watch(gun, strong, prisoners(), 2000, 30, null);
        rig.ok("приманки: под чужим огнём не стоят", run.waited == 0, run);
        rig.ok("приманки: из-под него идут дальше", run.enteredAt >= 0, run);
    }

    /** Проход в две клетки: стоящий запер бы тех, кого ждёт. */
    private void corridor(){
        begin(Tactic.bait, tiles -> {
            pen(tiles);
            for(int x = 100; x <= 150; x++){
                tiles.getn(x, 36).setBlock(Blocks.stoneWall);
                tiles.getn(x, 39).setBlock(Blocks.stoneWall);
            }
            //восточный конец закрыт, иначе отряд выходит назад и обходит коридор снаружи
            for(int y = 37; y <= 38; y++) tiles.getn(150, y).setBlock(Blocks.stoneWall);
        });
        Turret.TurretBuild gun = foreshadow();
        Seq<Unit> strong = new Seq<>();
        strong.add(strong(136, 37).first(), strong(139, 38).first());
        Run run = watch(gun, strong, prisoners(), 2000, 30, null);
        rig.ok("приманки: в узком проходе не встают", run.waited == 0, run);
        rig.ok("приманки: проходят его", run.enteredAt >= 0, run);
    }

    private void giant(){
        begin(Tactic.bait, BaitTests::pen);
        Turret.TurretBuild gun = foreshadow();
        Seq<Unit> strong = Seq.with(spawn(UnitTypes.reign, 136, 38));
        Run run = watch(gun, strong, prisoners(), 2500, 30, null);
        rig.ok("приманки: гигант царапину не пережидает", run.waited == 0, run);
        rig.ok("приманки: гигант дошёл до турели", run.enteredAt >= 0, run);
    }

    private void titan(){
        begin(Tactic.bait, BaitTests::pen);
        //у Титана досягаемость меньше: загон должен оставаться «на подходе», поэтому турель ближе к нему
        Turret.TurretBuild gun = gun(Blocks.titan, 80, 40, Items.thorium);
        Seq<Unit> strong = strong(138, 38, 42);
        Run run = watch(gun, strong, prisoners(), 2500, 30, null);
        rig.ok("приманки: перед Титаном тоже ждут", brain.squads.baits.posts() == 1 && run.waited > 0,
            brain.squads.baits.posts(), run);
        rig.ok("приманки: и потом идут", run.enteredAt >= 0, run);
    }

    private void unpowered(){
        begin(Tactic.bait, BaitTests::pen);
        Turret.TurretBuild gun = gun(Blocks.foreshadow, 60, 40, Items.surgeAlloy);
        Seq<Unit> strong = strong(136, 38, 42);
        Run run = watch(gun, strong, prisoners(), 1500, 30, null);
        rig.ok("приманки: турель без тока не в счёт", brain.squads.baits.posts() == 0 && run.waited == 0, run);
    }

    /** С разведкой ИИ не пережидает турель, которой ещё не видел. */
    private void unseen(){
        Core.settings.put(Brain.setRecon, true);
        begin(Tactic.bait, BaitTests::pen);
        foreshadow();
        prisoners();
        for(int t = 0; t < 200; t++) tick();
        rig.ok("приманки: невиданная турель не в счёт", brain.squads.baits.posts() == 0, brain.squads.baits.posts());
        Core.settings.put(Brain.setRecon, false);
    }

    private void switchedOff(){
        begin(Tactic.bait, BaitTests::pen);
        foreshadow();
        Seq<Unit> strong = strong(136, 38, 42);
        prisoners();
        boolean waited = false;
        for(int t = 0; t < 1000 && !waited; t++){
            tick();
            waited = baiting(strong.first());
        }
        float x = strong.first().x;
        Core.settings.put(Brain.setEnabled, false);
        for(int t = 0; t < 120; t++) tick();
        rig.ok("приманки: выключили мод посреди ожидания - стоявший пошёл",
            waited && strong.first().x < x - 20f && !baiting(strong.first()), waited, x, strong.first().x);
        rig.ok("приманки: выключенный мод ничего не помнит", brain.squads.baits.posts() == 0);
        Core.settings.put(Brain.setEnabled, true);
    }
}
