package enginetest;

import arc.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/** Этап 6а: клещи - горстка шумит на прямой дороге, основные силы заходят с другой стороны. */
public class PincerTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests help;
    private Building[] turrets = {};

    public PincerTests(Rig rig){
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
            walk();
            tooEarly();
            oneWay();
            quietRoad();
            tooFew();
            switchedOff();
            decoyLost();
            strike(true);
            strike(false);
            escorts();
            strangers();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- карта и приёмы ---

    /**
     * Глухой блок посередине: к ядру слева внизу можно пройти понизу (короче) или поверху.
     * Три турели у самого ядра простреливают конец обеих дорог.
     */
    private void map(Tactic tactic, boolean secondWay, boolean guns){
        rig.map(150, 90, tiles -> {
            for(int x = 30; x < 100; x++){
                for(int y = 24; y < 60; y++) tiles.getn(x, y).setBlock(Blocks.stoneWall);
            }
            if(!secondWay){
                for(int x = 60; x < 64; x++){
                    for(int y = 60; y < 90; y++) tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            }
        });
        if(guns){
            int[][] at = {{22, 14}, {20, 17}, {14, 22}};
            turrets = new Building[at.length];
            for(int i = 0; i < at.length; i++){
                turrets[i] = rig.turret(Blocks.duo, at[i][0], at[i][1], Items.copper);
                turrets[i].maxHealth = turrets[i].health = 1e9f;
            }
        }else{
            turrets = new Building[0];
        }
        help.core();
        help.unlock(tactic);
    }

    /** count юнитов плотной кучкой справа внизу. */
    private void horde(Seq<Unit> out, UnitType type, int count){
        for(int i = 0; i < count; i++){
            int n = out.size;
            out.add(help.spawn(type, 130 + n % 4 * 2, 26 + n / 4 * 2));
        }
    }

    private Seq<Unit> mixed(){
        Seq<Unit> units = new Seq<>();
        horde(units, UnitTypes.mace, 4);
        horde(units, UnitTypes.dagger, 8);
        return units;
    }

    private void run(int ticks){
        for(int i = 0; i < ticks; i++){
            if(i % 60 == 0) SquadTests.keepLoaded(turrets);
            rig.step(1);
        }
    }

    private Pincers.Plan active(){
        for(Pincers.Plan plan : brain.squads.pincers.plans()){
            if(plan.active()) return plan;
        }
        return null;
    }

    /** Крутит тики, пока клещи не начнутся. */
    private Pincers.Plan await(int limit){
        for(int i = 0; i < limit; i++){
            if(i % 60 == 0) SquadTests.keepLoaded(turrets);
            rig.step(1);
            Pincers.Plan plan = active();
            if(plan != null) return plan;
        }
        return null;
    }

    private int withRole(Squad.Role role){
        return brain.squads.list().count(s -> s.role() == role);
    }

    private static Seq<Unit> unitsOf(Squad squad){
        Seq<Unit> out = new Seq<>();
        for(Member m : squad.members()) out.add(m.unit());
        return out;
    }

    /** Куда ведёт дорога этого участника: самая высокая клетка на участке вдоль блока. */
    private int highestOnWay(Unit unit){
        SquadMember member = (SquadMember)unit.controller();
        Routes.Slot slot = brain.squads.pincers.slot(member, unit, unit.type.flowfieldPathType,
            brain.squads.toughnessFor(member, unit));
        if(slot == null || slot.field() == null) return -1;
        int[] path = new int[2000];
        int count = slot.field().trace(unit.tileX() + unit.tileY() * world.width(), path);
        int highest = 0;
        for(int i = 0; i < count; i++){
            int x = path[i] % world.width(), y = path[i] / world.width();
            if(x >= 40 && x < 90) highest = Math.max(highest, y);
        }
        return highest;
    }

    private static boolean goesTop(RouteField field){
        if(field == null) return false;
        for(int[] path : field.paths){
            for(int node : path){
                int x = node % field.width, y = node / field.width;
                if(x >= 40 && x < 90 && y >= 60) return true;
            }
        }
        return false;
    }

    // --- проверки ---

    private void walk(){
        map(Tactic.pincers, true, true);
        Seq<Unit> units = mixed();
        Pincers.Plan plan = await(900);
        rig.ok("отряд разделился на клещи", plan != null);
        if(plan == null) return;

        Squad flank = plan.flank(), decoy = plan.decoy();
        rig.ok("одна приманка и одни основные силы",
            withRole(Squad.Role.decoy) == 1 && withRole(Squad.Role.flank) == 1 && decoy != null && decoy != flank);
        if(decoy == null) return;
        Seq<Unit> noisy = unitsOf(decoy), main = unitsOf(flank);
        rig.ok("шуметь ушли трое из двенадцати", noisy.size == 3 && main.size == 9, noisy.size, main.size);
        rig.ok("и это самые дешёвые - кинжалы", !noisy.contains(u -> u.type != UnitTypes.dagger));
        rig.ok("разделились ещё далеко от огня", !noisy.contains(u -> u.x < 100 * tilesize));

        int way = highestOnWay(main.first());
        rig.ok("дорога основных сил идёт поверху", way >= 60, way);
        rig.ok("дорога обхода есть среди маршрутов", brain.routes.slots().contains(Routes.Slot::flank));
        //турели не менялись, и поле с тех пор не пересчитывали: линия должна быть уже с первого расчёта
        Routes.Slot drawn = brain.routes.slots().find(s -> s.flank() && goesTop(s.field()));
        rig.ok("и её линия видна на карте: идёт поверху", drawn != null);

        //кто каким проходом на самом деле прошёл: смотрим на участке вдоль блока
        ObjectSet<Unit> top = new ObjectSet<>(), bottom = new ObjectSet<>();
        boolean decoyHeld = false, mergedBack = false, flankArrived = false;
        int ended = -1;
        for(int i = 0; i < 7000 && ended < 0; i++){
            if(i % 60 == 0) SquadTests.keepLoaded(turrets);
            rig.step(1);
            for(Unit u : units){
                if(u.x < 40 * tilesize || u.x >= 90 * tilesize) continue;
                (u.y >= 55 * tilesize ? top : bottom).add(u);
            }
            if(active() != null){
                for(Unit u : noisy) decoyHeld |= SquadTests.holding(u);
                mergedBack |= SquadTests.squadOf(noisy.first()) == SquadTests.squadOf(main.first());
            }else{
                ended = i;
                flankArrived = main.count(u -> u.within(world.build(10, 10), 320f)) > 0;
            }
        }
        int mainTop = main.count(u -> top.contains(u) && !bottom.contains(u));
        int noisyBottom = noisy.count(u -> bottom.contains(u) && !top.contains(u));
        rig.ok("основные силы прошли верхним проходом", mainTop == main.size, mainTop, "из", main.size);
        rig.ok("приманка прошла нижним", noisyBottom == noisy.size, noisyBottom, "из", noisy.size);
        rig.ok("приманка никого не ждала", !decoyHeld);
        rig.ok("обратно половины не слились", !mergedBack);
        rig.ok("клещи закончились, когда обход дошёл до ядра", ended >= 0 && flankArrived, ended, flankArrived);
        rig.ok("роли после клещей сняты",
            withRole(Squad.Role.decoy) == 0 && withRole(Squad.Role.flank) == 0 && brain.squads.pincers.plans().isEmpty());

        //свежая орава сразу после: у команды перерыв
        Seq<Unit> more = mixed();
        rig.ok("сразу вторые клещи не затеваются", await(1200) == null, more.size);
    }

    private void tooEarly(){
        map(Tactic.transport, true, true);
        mixed();
        rig.ok("без нужного опыта клещей нет", await(1200) == null && brain.squads.pincers.plans().isEmpty());
    }

    private void oneWay(){
        map(Tactic.pincers, false, true);
        Seq<Unit> units = mixed();
        boolean asked = false;
        Pincers.Plan plan = null;
        for(int i = 0; i < 900 && plan == null; i++){
            if(i % 60 == 0) SquadTests.keepLoaded(turrets);
            rig.step(1);
            asked |= brain.squads.pincers.plans().size > 0;
            plan = active();
        }
        rig.ok("с одним проходом обход считали", asked);
        rig.ok("и отбраковали: отряд цел", plan == null && withRole(Squad.Role.flank) == 0
            && units.count(u -> SquadTests.squadOf(u) == SquadTests.squadOf(units.first())) == units.size);
        run(60);
        rig.ok("плана после этого не осталось", brain.squads.pincers.plans().isEmpty());
    }

    private void quietRoad(){
        map(Tactic.pincers, true, false);
        mixed();
        boolean asked = false;
        for(int i = 0; i < 900; i++){
            rig.step(1);
            asked |= brain.squads.pincers.plans().size > 0;
        }
        rig.ok("на дороге без турелей отвлекать некого", !asked);
    }

    private void tooFew(){
        map(Tactic.pincers, true, true);
        horde(new Seq<>(), UnitTypes.dagger, PincerRules.minSize - 1);
        rig.ok("пятерых не делят", await(900) == null && brain.squads.pincers.plans().isEmpty());
    }

    private void switchedOff(){
        map(Tactic.pincers, true, true);
        mixed();
        if(await(900) == null){
            rig.ok("клещи для проверки выключения начались", false);
            return;
        }
        help.unlock(Tactic.transport);
        run(20);
        rig.ok("тактику выключили - роли сняты", brain.squads.pincers.plans().isEmpty()
            && withRole(Squad.Role.decoy) == 0 && withRole(Squad.Role.flank) == 0);

        map(Tactic.pincers, true, true);
        mixed();
        if(await(900) == null){
            rig.ok("клещи для проверки настройки начались", false);
            return;
        }
        Core.settings.put(Brain.setEnabled, false);
        run(5);
        rig.ok("весь ИИ выключили - клещей и отрядов нет",
            brain.squads.pincers.plans().isEmpty() && brain.squads.list().isEmpty());
        Core.settings.put(Brain.setEnabled, true);
    }

    private void decoyLost(){
        map(Tactic.pincers, true, true);
        mixed();
        Pincers.Plan plan = await(900);
        if(plan == null || plan.decoy() == null){
            rig.ok("клещи для проверки гибели приманки начались", false);
            return;
        }
        Seq<Unit> main = unitsOf(plan.flank());
        for(Unit u : unitsOf(plan.decoy())) u.remove();
        run(60);
        rig.ok("приманку перебили - обход продолжается", plan.active() && plan.decoy() == null);
        rig.ok("и идёт по-прежнему поверху", highestOnWay(main.first()) >= 60);

        for(Unit u : main) u.remove();
        run(30);
        rig.ok("перебили всех - план убран", brain.squads.pincers.plans().isEmpty());
    }

    /** Посторонняя горстка, оказавшаяся рядом, ни приманку, ни обход в себя не втягивает. */
    private void strangers(){
        map(Tactic.pincers, true, true);
        //появляется раньше орды и поодаль: свой отряд, и в списке он стоит впереди приманки
        Seq<Unit> others = new Seq<>();
        for(int i = 0; i < SquadRules.minToRally; i++) others.add(help.spawn(UnitTypes.dagger, 132 + i * 2, 80));
        Seq<Unit> units = mixed();
        Pincers.Plan plan = await(900);
        if(plan == null || plan.decoy() == null){
            rig.ok("клещи для проверки посторонних начались", false);
            return;
        }
        Squad decoy = plan.decoy(), flank = plan.flank();
        int noisy = decoy.size(), main = flank.size();
        Squad theirs = SquadTests.squadOf(others.first());
        rig.ok("посторонние - отдельный отряд, и он в списке раньше приманки",
            theirs != null && theirs != flank && theirs != decoy
                && brain.squads.list().indexOf(theirs, true) < brain.squads.list().indexOf(decoy, true));
        //переносим прямо к приманке (прыжками, чтобы не распались по дороге)
        int tx = (int)(decoy.x() / tilesize), ty = (int)(decoy.y() / tilesize);
        int fx = others.first().tileX(), fy = others.first().tileY();
        int hops = 1 + (int)(Math.max(Math.abs(tx - fx), Math.abs(ty - fy)) / 40);
        for(int h = 1; h <= hops; h++){
            tx = (int)(decoy.x() / tilesize);
            ty = (int)(decoy.y() / tilesize);
            hop(others, fx + (tx - fx) * h / hops, fy + (ty - fy) * h / hops);
        }
        run(40);
        rig.ok("приманка и обход остались при своём составе", plan.active() && plan.decoy() == decoy
            && decoy.size() == noisy && flank.size() == main, decoy.size(), noisy, flank.size(), main);
        rig.ok("а посторонние в них не влились", others.count(u -> SquadTests.squadOf(u) == decoy
            || SquadTests.squadOf(u) == flank) == 0);
    }

    /**
     * Переносит кучку ближе к цели. Прыжками не длиннее радиуса отряда и с обходом отрядов после каждого:
     * иначе перенесённые считались бы отбившимися и вышли бы из отряда.
     */
    private void hop(Seq<Unit> units, int tx, int ty){
        for(int i = 0; i < units.size; i++) units.get(i).set((tx + i % 3 * 2) * tilesize, (ty + i / 3 * 2) * tilesize);
        run(16);
    }

    /**
     * Половина обхода уже у огня, половина далеко позади. Сама по себе она ждала бы остальных;
     * а пока приманка под огнём - бьёт сразу.
     */
    private void strike(boolean noise){
        map(Tactic.pincers, true, true);
        mixed();
        Pincers.Plan plan = await(900);
        if(plan == null || plan.decoy() == null){
            rig.ok("клещи для проверки удара начались", false);
            return;
        }
        Seq<Unit> main = unitsOf(plan.flank());
        Squad flank = plan.flank();
        if(noise){
            Seq<Unit> noisy = unitsOf(plan.decoy());
            hop(noisy, 95, 12);
            hop(noisy, 65, 12);
            hop(noisy, 36, 10);
        }
        //по открытым местам вдоль верхней дороги
        hop(main, 110, 72);
        hop(main, 70, 74);
        hop(main, 30, 74);
        int near = main.size / 2 + 1;
        for(int i = 0; i < main.size; i++){
            Unit u = main.get(i);
            //до турели в (14, 22) отсюда чуть больше её дальности: здесь ещё тихо, а в пяти клетках - уже огонь
            if(i < near) u.set((12 + i % 3 * 2) * tilesize, (46 + i / 3 * 2) * tilesize);
            else u.set((12 + i % 3 * 2) * tilesize, (74 + i / 3 * 2) * tilesize);
        }
        boolean gathered = false, attacked = false;
        for(int i = 0; i < 150; i++){
            if(i % 60 == 0) SquadTests.keepLoaded(turrets);
            rig.step(1);
            gathered |= flank.state() == Squad.State.gather;
            attacked |= flank.state() == Squad.State.assault;
        }
        rig.ok("перенесённый отряд остался тем же", plan.active() && brain.squads.list().contains(flank, true)
            && flank.size() == main.size, flank.size());
        if(noise){
            rig.ok("приманка шумит - обход бьёт, не дожидаясь всех", attacked, gathered, flank.state());
        }else{
            rig.ok("без шума обход копится как обычно", gathered && !attacked, gathered, flank.state());
        }
    }

    /** Саппорты и те, кого они прикрывают, остаются с основными силами. */
    private void escorts(){
        map(Tactic.pincers, true, true);
        Seq<Unit> units = new Seq<>();
        horde(units, UnitTypes.pulsar, 2);
        horde(units, UnitTypes.mace, 7);
        Pincers.Plan plan = await(900);
        rig.ok("отряд с саппортами тоже делится", plan != null && plan.decoy() != null);
        if(plan == null || plan.decoy() == null) return;
        Seq<Unit> noisy = unitsOf(plan.decoy());
        rig.ok("саппорт дешевле булавы, но шуметь не идёт", !noisy.contains(u -> u.type == UnitTypes.pulsar), noisy.size);

        boolean followsDecoy = false;
        for(int i = 0; i < 600 && plan.active(); i++){
            if(i % 60 == 0) SquadTests.keepLoaded(turrets);
            rig.step(1);
            for(Unit u : units){
                if(!(u.controller() instanceof SquadMember m)) continue;
                Unit anchor = m.member().anchor();
                if(anchor != null && noisy.contains(anchor)) followsDecoy = true;
            }
        }
        rig.ok("и за приманкой никто из саппортов не увязался", !followsDecoy);

        //свежий саппорт прямо возле приманки, когда основные силы уже далеко: за ней ему всё равно не ходить.
        //Приманка здесь из булав - они крепче пульсара, и без запрета он взял бы их в опекаемые
        map(Tactic.pincers, true, true);
        units = new Seq<>();
        horde(units, UnitTypes.mace, 9);
        plan = await(900);
        if(plan == null || plan.decoy() == null){
            rig.ok("клещи для проверки нового саппорта начались", false);
            return;
        }
        noisy = unitsOf(plan.decoy());
        run(500);
        Unit first = noisy.first();
        Unit healer = help.spawn(UnitTypes.pulsar, first.tileX() + 1, first.tileY());
        boolean tagged = false, close = false;
        for(int i = 0; i < 200 && plan.active() && plan.decoy() != null; i++){
            if(i % 60 == 0) SquadTests.keepLoaded(turrets);
            rig.step(1);
            if(!(healer.controller() instanceof SquadMember m) || m.member().squad() == null) continue;
            close |= healer.within(first, 120f);
            Unit anchor = m.member().anchor();
            tagged |= anchor != null && noisy.contains(anchor);
        }
        rig.ok("новый саппорт рядом с приманкой не берётся её опекать", !tagged, "был рядом", close);
    }
}
