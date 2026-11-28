package enginetest;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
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

/** Этап 6б: под взрывами враги расходятся, а перед огнём дальнобойные пропускают вперёд ближний бой. */
public class SpreadTests{
    /** Не 1e9: у float возле миллиарда шаг 64, и урон считался бы с ошибкой в целый снаряд. */
    private static final float toughHealth = 1_000_000f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests help;
    private final Seq<Building> turrets = new Seq<>();
    private final Seq<Item> ammo = new Seq<>();

    public SpreadTests(Rig rig){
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
            layers();
            ground();
            harmless();
            causeway();
            air();
            formation();
            shieldsAhead();
            quietRoad();
            noShields();
            narrow();
            switchedOff();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    private void begin(int w, int h, arc.func.Cons<Tiles> extra, Tactic tactic){
        rig.map(w, h, extra);
        turrets.clear();
        ammo.clear();
        help.core();
        help.unlock(tactic);
        Mathf.rand.setSeed(12345);
    }

    private Building gun(Block block, int x, int y, Item item){
        Building build = rig.turret(block, x, y, item);
        build.maxHealth = build.health = 1e9f;
        turrets.add(build);
        ammo.add(item);
        return build;
    }

    private Unit spawn(UnitType type, int tx, int ty){
        Unit unit = help.spawn(type, tx, ty);
        //запас здоровья только на деле: по maxHealth строй решает, кто кому щит
        unit.maxHealth = type.health;
        unit.health = toughHealth;
        return unit;
    }

    private void tick(int t){
        if(t % 60 == 0){
            for(int i = 0; i < turrets.size; i++) Rig.fill(turrets.get(i), ammo.get(i));
        }
        rig.step(1);
    }

    private void run(int ticks){
        for(int i = 0; i < ticks; i++) tick(i);
    }

    private static float lost(Seq<Unit> units){
        float sum = 0f;
        for(Unit u : units) sum += toughHealth - u.health;
        return sum;
    }

    private boolean underGuns(Unit unit){
        for(Building b : turrets){
            if(unit.within(b, ((BaseTurret.BaseTurretBuild)b).range())) return true;
        }
        return false;
    }

    private static float nearestOther(Unit unit, Seq<Unit> units){
        float best = Float.MAX_VALUE;
        for(Unit other : units){
            if(other != unit) best = Math.min(best, unit.dst(other));
        }
        return best;
    }

    private static class Result{
        float damage, spacing;
        int samples, through, wet, trailed, finish = -1;

        @Override
        public String toString(){
            return "урон " + Mathf.round(damage) + ", сосед под огнём " + Mathf.round(spacing * 10f) / 10f
                + " (замеров " + samples + "), прошли " + through + ", в глубине " + wet + ", тормозили ходы " + trailed
                + ", за " + finish;
        }
    }

    /** Ведёт группу мимо турелей и меряет, как тесно она шла под огнём и сколько получила. */
    private Result march(Seq<Unit> units, int limit, float doneX){
        Result result = new Result();
        IntSet done = new IntSet(), wet = new IntSet();
        float sum = 0f;
        for(int t = 0; t < limit && done.size < units.size; t++){
            tick(t);
            for(Unit unit : units){
                if(unit.x < doneX) done.add(unit.id);
                if(!unit.isFlying() && unit.floorOn() != null && unit.floorOn().isDeep()) wet.add(unit.id);
                if(unit.controller() instanceof RampantGroundAI ai && ai.trailing()) result.trailed++;
                if(underGuns(unit)){
                    sum += nearestOther(unit, units);
                    result.samples++;
                }
            }
            if(done.size == units.size) result.finish = t;
        }
        result.damage = lost(units);
        result.spacing = result.samples == 0 ? 0f : sum / result.samples;
        result.through = done.size;
        result.wet = wet.size;
        return result;
    }

    // --- наборы ---

    private void layers(){
        begin(150, 90, null, Tactic.spread);
        Building hail = gun(Blocks.hail, 40, 60, Items.graphite);
        gun(Blocks.duo, 120, 60, Items.copper);
        Building flak = gun(Blocks.scatter, 80, 20, Items.lead);
        Building empty = rig.place(Blocks.hail, 120, 20, Team.sharded);
        spawn(UnitTypes.dagger, 145, 85);
        run(90);

        Intel intel = brain.intel(Team.crux);
        rig.ok("разведка заведена", intel != null);
        if(intel == null) return;
        float hailSplash = ((ItemTurret)Blocks.hail).ammoTypes.get(Items.graphite).splashDamageRadius;
        float flakSplash = ((ItemTurret)Blocks.scatter).ammoTypes.get(Items.lead).splashDamageRadius;
        float range = ((BaseTurret.BaseTurretBuild)hail).range();

        float near = intel.grid.sample(intel.grid.splashGround, hail.x + 100f, hail.y);
        rig.ok("под градом виден радиус его взрыва", near == hailSplash && hailSplash >= SpreadRules.minSplash,
            near, hailSplash);
        rig.ok("его заметно ещё на подходе, до края досягаемости",
            intel.grid.sample(intel.grid.splashGround, hail.x + range + 30f, hail.y) == hailSplash, range);
        rig.ok("а далеко от него - пусто",
            intel.grid.sample(intel.grid.splashGround, hail.x + range + 110f, hail.y) == 0f);
        rig.ok("град по воздуху не бьёт - в воздушном слое его нет",
            intel.grid.sample(intel.grid.splashAir, hail.x + 100f, hail.y) == 0f);
        rig.ok("двойная медью не взрывается", intel.grid.sample(intel.grid.splashGround, 120 * tilesize, 60 * tilesize) == 0f);
        rig.ok("зенитка взрывается только в воздухе",
            intel.grid.sample(intel.grid.splashAir, flak.x, flak.y) == flakSplash
            && intel.grid.sample(intel.grid.splashGround, flak.x, flak.y) == 0f, flakSplash);
        rig.ok("пустой град расходиться не заставляет",
            intel.grid.sample(intel.grid.splashGround, empty.x, empty.y) == 0f);
    }

    private Result groundRun(Tactic tactic, Block block, int gunY, Item item){
        //карта узкая: обойти турели негде, если они поставлены достаточно близко к дороге
        begin(150, 32, null, tactic);
        for(int i = 0; i < 3; i++) gun(block, 50 + i * 5, gunY, item);
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < 16; i++) units.add(spawn(UnitTypes.dagger, 100 + i % 4, 9 + i / 4));
        return march(units, 2400, 25 * tilesize);
    }

    private void ground(){
        //уклонение само разводит толпу под градом, поэтому строй замеряется без него
        Result tight, wide;
        brain.muted.add(Tactic.dodge);
        try{
            tight = groundRun(Tactic.pincers, Blocks.hail, 28, Items.graphite);
            wide = groundRun(Tactic.spread, Blocks.hail, 28, Items.graphite);
        }finally{
            brain.muted.remove(Tactic.dodge);
        }
        log("толпой: " + tight);
        log("врассыпную: " + wide);
        rig.ok("оба прогона были под огнём и дошли", tight.samples > 500 && wide.samples > 500
            && tight.through == 16 && wide.through == 16 && tight.damage > 0f);
        rig.ok("под градом сосед заметно дальше", wide.spacing > tight.spacing * 1.35f, tight.spacing, wide.spacing);
        rig.ok("и урона получено меньше", wide.damage < tight.damage * 0.85f, tight.damage, wide.damage);

        Result both = groundRun(Tactic.spread, Blocks.hail, 28, Items.graphite);
        log("врассыпную с уклонением: " + both);
        rig.ok("с уклонением урона ещё меньше, и все доходят, не застревая", both.through == 16
            && both.damage < wide.damage * 0.7f && both.finish >= 0 && both.finish < wide.finish * 1.7f,
            both.damage, wide.damage, both.finish, wide.finish);
    }

    private void harmless(){
        //двойная достаёт на 20 клеток: из середины карты - по всей ширине
        Result plain = groundRun(Tactic.pincers, Blocks.duo, 18, Items.copper);
        Result same = groundRun(Tactic.spread, Blocks.duo, 18, Items.copper);
        log("под двойными без тактики: " + plain);
        log("под двойными с тактикой: " + same);
        rig.ok("под двойными расходиться не из-за чего: идут так же тесно",
            same.through == 16 && plain.samples > 500 && same.samples > 500
                && Math.abs(same.spacing - plain.spacing) < plain.spacing * 0.15f, plain.spacing, same.spacing);
    }

    private Result causewayRun(Tactic tactic, int low, int high, int count, int from){
        begin(150, 32, tiles -> {
            for(int x = 30; x < 85; x++){
                for(int y = 0; y < 32; y++){
                    if(y < low || y > high) tiles.getn(x, y).setFloor(Blocks.deepwater.asFloor());
                }
            }
            for(int i = 0; i < 3; i++) tiles.getn(50 + i * 5, 28).setFloor(Blocks.stone.asFloor());
        }, tactic);
        for(int i = 0; i < 3; i++) gun(Blocks.hail, 50 + i * 5, 28, Items.graphite);
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < count; i++) units.add(spawn(UnitTypes.dagger, from + i % 4, 9 + i / 4 % 3));
        return march(units, 3000, 25 * tilesize);
    }

    /** Узкая насыпь через глубокую воду: расходиться некуда, и из-за нас в воду никто не должен шагнуть. */
    private void causeway(){
        Result plain = causewayRun(Tactic.pincers, 9, 11, 12, 96);
        Result result = causewayRun(Tactic.spread, 9, 11, 12, 96);
        log("насыпь толпой: " + plain);
        log("насыпь врассыпную: " + result);
        rig.ok("по насыпи прошли все", plain.through == 12 && result.through == 12 && result.samples > 100);
        //на выходе с насыпи дорога идёт наискосок: срез угла через воду макал туда всех
        rig.ok("и в глубокую воду не шагнул никто", plain.wet == 0 && result.wet == 0, plain.wet, result.wet);

        //в клетку шириной отворот почти весь боковой: без отдельного щупа юниты понемногу сползали в воду
        //сползает не в каждой расстановке (зависит от того, кто кого теснит), поэтому их несколько
        int crowd = 0, through = 0, wet = 0;
        for(int[] setup : new int[][]{{12, 90}, {16, 96}, {20, 92}, {24, 96}}){
            Result thread = causewayRun(Tactic.spread, 10, 10, setup[0], setup[1]);
            log("насыпь в клетку врассыпную, " + setup[0] + " с клетки " + setup[1] + ": " + thread);
            crowd += setup[0];
            through += thread.through;
            wet += thread.wet;
        }
        rig.ok("и с насыпи в одну клетку боком никто не сполз", through == crowd && wet == 0, through, wet);
    }

    private Result airRun(Tactic tactic, int seed){
        begin(150, 40, null, tactic);
        Mathf.rand.setSeed(seed);
        //зенитка достаёт на 27 клеток: из середины карты не облететь. Лом рвётся шире свинца и без осколков
        for(int i = 0; i < 3; i++) gun(Blocks.scatter, 45 + i * 6, 20, Items.scrap);
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < 12; i++) units.add(spawn(UnitTypes.horizon, 110 + i % 4, 12 + i / 4));
        return march(units, 1200, 25 * tilesize);
    }

    /** Один пролёт зависит от везения зениток, поэтому урон складывается за несколько. */
    private void air(){
        float tightDamage = 0f, wideDamage = 0f, tightSpacing = 0f, wideSpacing = 0f;
        boolean flew = true;
        int seeds = 5;
        for(int seed = 1; seed <= seeds; seed++){
            Result tight = airRun(Tactic.pincers, seed);
            Result wide = airRun(Tactic.spread, seed);
            log("стая толпой: " + tight);
            log("стая врассыпную: " + wide);
            flew &= tight.samples > 100 && wide.samples > 100 && tight.through == 12 && wide.through == 12;
            tightDamage += tight.damage;
            wideDamage += wide.damage;
            tightSpacing += tight.spacing / seeds;
            wideSpacing += wide.spacing / seeds;
        }
        rig.ok("стая прошла под зенитками", flew);
        rig.ok("под зенитками летят шире", wideSpacing > tightSpacing * 1.25f, tightSpacing, wideSpacing);
        rig.ok("и за пять пролётов получают меньше", wideDamage < tightDamage * 0.9f, tightDamage, wideDamage);
    }

    private static class Entry{
        float shields, rear;
        int shieldCount, rearCount, trailed, shieldTrailed, marked, through;

        @Override
        public String toString(){
            return "ближний бой вошёл под огонь в среднем на " + Mathf.round(shields) + " (" + shieldCount
                + "), задний ряд на " + Mathf.round(rear) + " (" + rearCount + "), тормозили ходы " + trailed
                + ", щиты тормозили " + shieldTrailed + ", прошли " + through;
        }
    }

    /**
     * Кинжалы стартуют впереди булав, запоминаем, кто и когда вошёл под огонь. Крепости тут не годятся:
     * под двойными они не идут в огонь вовсе, а расстреливают их издалека. Всего пятеро - меньше, чем нужно
     * клещам: иначе они (открываются вместе со строем) забрали бы всех кинжалов в приманку.
     */
    private Entry formationRun(Tactic tactic){
        begin(150, 32, null, tactic);
        for(int i = 0; i < 4; i++) gun(Blocks.duo, 50 + i * 4, 18, Items.copper);
        Seq<Unit> rear = new Seq<>(), shields = new Seq<>();
        for(int i = 0; i < 3; i++) rear.add(spawn(UnitTypes.dagger, 100, 8 + i * 3));
        for(int i = 0; i < 2; i++) shields.add(spawn(UnitTypes.mace, 108, 9 + i * 4));

        Entry result = new Entry();
        IntSet entered = new IntSet(), done = new IntSet();
        for(int t = 0; t < 2400; t++){
            tick(t);
            for(int group = 0; group < 2; group++){
                for(Unit unit : group == 0 ? shields : rear){
                    if(unit.x < 25 * tilesize) done.add(unit.id);
                    if(unit.controller() instanceof RampantGroundAI ai && ai.trailing()){
                        if(group == 0) result.shieldTrailed++;
                        else result.trailed++;
                    }
                    if(underGuns(unit) && entered.add(unit.id)){
                        if(group == 0){
                            result.shields += t;
                            result.shieldCount++;
                        }else{
                            result.rear += t;
                            result.rearCount++;
                        }
                    }
                }
            }
            if(t == 120){
                for(Unit unit : rear) if(rearguard(unit)) result.marked++;
                for(Unit unit : shields) if(rearguard(unit)) result.marked += 100;
            }
        }
        result.through = done.size;
        if(result.shieldCount > 0) result.shields /= result.shieldCount;
        if(result.rearCount > 0) result.rear /= result.rearCount;
        return result;
    }

    private static boolean rearguard(Unit unit){
        return unit.controller() instanceof SquadMember m && m.member().rearguard();
    }

    private void formation(){
        Entry loose = formationRun(Tactic.pincers);
        Entry formed = formationRun(Tactic.spread);
        log("без строя: " + loose);
        log("строем: " + formed);
        rig.ok("без строя кинжалы идут под огонь первыми", loose.rearCount == 3 && loose.shieldCount == 2
            && loose.rear < loose.shields && loose.trailed == 0 && loose.marked == 0);
        rig.ok("в задний ряд записаны кинжалы, а не булавы", formed.marked == 3, formed.marked);
        rig.ok("строем булавы входят под огонь раньше кинжалов", formed.rearCount == 3 && formed.shieldCount == 2
            && formed.shields < formed.rear, formed.shields, formed.rear);
        rig.ok("притормаживают только кинжалы", formed.trailed > 0 && formed.shieldTrailed == 0,
            formed.trailed, formed.shieldTrailed);
        rig.ok("и все в итоге доходят", formed.through == 5, formed.through);
    }

    /** Щиты уже впереди - ждать нечего: задний ряд и под огнём идёт полным ходом. */
    private void shieldsAhead(){
        begin(150, 32, null, Tactic.spread);
        for(int i = 0; i < 4; i++) gun(Blocks.duo, 76 + i * 4, 18, Items.copper);
        Seq<Unit> rear = new Seq<>(), shields = new Seq<>();
        for(int i = 0; i < 3; i++) rear.add(spawn(UnitTypes.dagger, 104, 8 + i * 3));
        for(int i = 0; i < 2; i++) shields.add(spawn(UnitTypes.mace, 92, 9 + i * 4));

        int samples = 0, trailed = 0;
        for(int t = 0; t < 600; t++){
            tick(t);
            for(Unit unit : rear){
                //считаем только тех, от кого все щиты заведомо впереди
                if(!rearguard(unit) || !underGuns(unit)
                    || !shields.allMatch(s -> unit.x - s.x > 4f * tilesize)) continue;
                samples++;
                if(unit.controller() instanceof RampantGroundAI ai && ai.trailing()) trailed++;
            }
        }
        rig.ok("когда щиты впереди, задний ряд под огнём не мешкает", samples > 300 && trailed == 0, samples, trailed);
    }

    /** Огня впереди нет - строиться незачем, даже если щиты отстали. */
    private void quietRoad(){
        begin(150, 32, null, Tactic.spread);
        Seq<Unit> rear = new Seq<>();
        for(int i = 0; i < 3; i++) rear.add(spawn(UnitTypes.dagger, 100, 8 + i * 3));
        for(int i = 0; i < 2; i++) spawn(UnitTypes.mace, 108, 9 + i * 4);

        int marked = 0, trailed = 0;
        for(int t = 0; t < 600; t++){
            tick(t);
            for(Unit unit : rear){
                if(rearguard(unit)) marked++;
                if(unit.controller() instanceof RampantGroundAI ai && ai.trailing()) trailed++;
            }
        }
        rig.ok("на пустой дороге задний ряд отставших щитов не ждёт", marked > 300 && trailed == 0, marked, trailed);
    }

    /** Трём крепостям с парой кинжалов прятаться не за кого: идут как обычно. */
    private void noShields(){
        begin(150, 32, null, Tactic.spread);
        for(int i = 0; i < 4; i++) gun(Blocks.duo, 50 + i * 4, 18, Items.copper);
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < 3; i++) units.add(spawn(UnitTypes.fortress, 96, 8 + i * 3));
        for(int i = 0; i < 2; i++) units.add(spawn(UnitTypes.dagger, 100, 9 + i * 3));
        int trailed = 0, marked = 0;
        for(int t = 0; t < 900; t++){
            tick(t);
            for(Unit unit : units){
                if(unit.controller() instanceof RampantGroundAI ai && ai.trailing()) trailed++;
                if(rearguard(unit)) marked++;
            }
        }
        rig.ok("с горсткой щитов задних рядов нет", trailed == 0 && marked == 0, trailed, marked);
    }

    private Result narrowRun(Tactic tactic){
        begin(150, 32, tiles -> {
            for(int x = 55; x < 100; x++){
                for(int y = 0; y < 32; y++){
                    if(y < 9 || y > 10) tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            }
        }, tactic);
        //турели стоят прямо в толще стен и достают внутрь прохода
        for(int i = 0; i < 3; i++) gun(Blocks.duo, 56 + i * 4, 22, Items.copper);
        Seq<Unit> units = new Seq<>();
        //кинжалы уже в горле прохода, булавы за ними
        for(int i = 0; i < 4; i++) units.add(spawn(UnitTypes.dagger, 93 + i, 9 + i % 2));
        for(int i = 0; i < 6; i++) units.add(spawn(UnitTypes.mace, 101 + i * 2, 10));
        return march(units, 4200, 40 * tilesize);
    }

    /** Задний ряд заперт в узком проходе перед своими щитами: медленный шаг не должен стать пробкой. */
    private void narrow(){
        Result plain = narrowRun(Tactic.pincers);
        Result result = narrowRun(Tactic.spread);
        log("проход без строя: " + plain);
        log("проход строем: " + result);
        rig.ok("из узкого прохода вышли все", plain.through == 10 && result.through == 10, plain.through, result.through);
        //без этого следующая проверка ничего не значит: строй мог в проходе вовсе не включиться
        rig.ok("в проходе задний ряд правда притормаживал", plain.trailed == 0 && result.trailed > 0,
            plain.trailed, result.trailed);
        rig.ok("и строй не сделал из прохода пробку", result.finish >= 0 && result.finish <= plain.finish * 1.6f,
            plain.finish, result.finish);
    }

    private void switchedOff(){
        begin(150, 32, null, Tactic.spread);
        for(int i = 0; i < 4; i++) gun(Blocks.duo, 50 + i * 4, 18, Items.copper);
        Seq<Unit> rear = new Seq<>();
        for(int i = 0; i < 2; i++) rear.add(spawn(UnitTypes.dagger, 112, 8 + i * 3));
        for(int i = 0; i < 8; i++) spawn(UnitTypes.mace, 118 + i / 3 * 2, 8 + i % 3 * 3);
        run(150);
        boolean was = rear.allMatch(SpreadTests::rearguard);
        Core.settings.put(Brain.setEnabled, false);
        run(60);
        rig.ok("мод выключили - строя больше нет", was && !rear.contains(SpreadTests::rearguard), was);
        Core.settings.put(Brain.setEnabled, true);
    }

    private static void log(String text){
        arc.util.Log.info("[RAMPANTTEST] .. " + text);
    }
}
