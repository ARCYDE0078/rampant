package enginetest;

import arc.*;
import arc.func.*;
import arc.math.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Этап 4: дальнобойные расстреливают турели с расстояния, где турели их не достают. */
public class KiteTests{
    private static final float duoRange = 160f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public KiteTests(Rig rig){
        this.rig = rig;
        brain = rig.brain;
        squads = new SquadTests(rig);
    }

    public void run(){
        Core.settings.put(Brain.setEnabled, true);
        Core.settings.put(Brain.setRecon, false);
        Core.settings.put(Experience.setDebugXp, -1);
        brain.routes.setExecutor(Runnable::run);
        try{
            locked();
            snipes(UnitTypes.fortress, "крепость", 92);
            snipes(UnitTypes.corvus, "ворон", 110);
            snipes(UnitTypes.conquer, "танк «Покоритель»", 100);
            ship();
            seaSnipes(UnitTypes.minke, "минке");
            seaSnipes(UnitTypes.cyerce, "цирс");
            burstSnipes();
            wardNear();
            wardFar();
            backsAway();
            shipBacksAway();
            otherTurret();
            tooShort();
            futile();
            switchedOff();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    private static boolean kiting(Unit unit){
        return unit.controller() instanceof RampantGroundAI g && g.kiting();
    }

    private static String where(Unit unit){
        return "(" + Mathf.round(unit.x / 8f) + "," + Mathf.round(unit.y / 8f) + ")";
    }

    /** Открытая карта с одной двойкой посередине. */
    private Building openMap(Cons<Tiles> extra){
        rig.map(150, 70, extra);
        squads.core();
        return durable(rig.turret(Blocks.duo, 60, 35, Items.copper), 1e6f);
    }

    private static Building durable(Building build, float health){
        build.maxHealth = build.health = health;
        return build;
    }

    private static Cons<Tiles> sea(){
        //вся карта - вода, кроме пятачков под ядром и турелью
        return tiles -> {
            for(int x = 0; x < 150; x++){
                for(int y = 0; y < 70; y++){
                    boolean land = (x < 16 && y < 16) || (Math.abs(x - 60) <= 1 && Math.abs(y - 35) <= 1);
                    if(!land) tiles.getn(x, y).setFloor(Blocks.deepwater.asFloor());
                }
            }
        };
    }

    /** Что было за время наблюдения. */
    private static class Watch{
        /** Самое близкое расстояние до турели за всё время и после того, как юнит начал обстрел. */
        float closest = Float.MAX_VALUE, closestKiting = Float.MAX_VALUE;
        int firstKiting = -1, kitingTicks;
        /** Расстояние в момент, когда обстрел начался. */
        float atStart;
        float distance, damage;

        @Override
        public String toString(){
            return "closest=" + (int)closest + " atStart=" + (int)atStart
                + " closestKiting=" + (int)closestKiting + " first=" + firstKiting
                + " kitingTicks=" + kitingTicks + " distance=" + (int)distance + " damage=" + (int)damage;
        }
    }

    private Watch watch(Unit unit, Building turret, int ticks){
        return watch(unit, turret, ticks, Items.copper);
    }

    private Watch watch(Unit unit, Building turret, int ticks, Item ammo){
        Watch w = new Watch();
        float start = turret.health;
        for(int t = 0; t < ticks; t++){
            if(t % 60 == 0 && turret.isValid()) Rig.fill(turret, ammo);
            squads.tick();
            float distance = unit.dst(turret);
            w.closest = Math.min(w.closest, distance);
            if(kiting(unit)){
                if(w.firstKiting < 0){
                    w.firstKiting = t;
                    w.atStart = distance;
                }
                w.kitingTicks++;
            }
            if(w.firstKiting >= 0 && kiting(unit)) w.closestKiting = Math.min(w.closestKiting, distance);
        }
        w.distance = unit.dst(turret);
        w.damage = start - turret.health;
        return w;
    }

    /** Граница, за которой турель уже достаёт до юнита. */
    private static float edge(UnitType type){
        return duoRange + type.hitSize / 2f;
    }

    // --- сами проверки ---

    private void locked(){
        Building duo = openMap(null);
        squads.unlock(Tactic.retreat);
        Unit unit = squads.spawn(UnitTypes.fortress, 92, 35);
        Watch w = watch(unit, duo, 400);
        rig.ok("пока тактика закрыта, никто не обстреливает издалека", w.kitingTicks == 0
            && unit.controller() instanceof RampantGroundAI, w);
    }

    private void snipes(UnitType type, String name, int tx){
        Building duo = openMap(null);
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(type, tx, 35);
        Watch w = watch(unit, duo, 1500);
        rig.ok(name + ": расстреливает двойку, не заходя под её огонь", w.firstKiting >= 0 && w.damage > 0f
            && w.closest >= edge(type), w, where(unit));
        rig.ok(name + ": стоит на позиции, пока турель жива", kiting(unit) && !unit.moving(),
            w, unit.vel.len());

        duo.health = 1f;
        watch(unit, duo, 600);
        float before = unit.dst(world.build(10, 10));
        squads.ticks(240);
        rig.ok(name + ": добил турель и пошёл дальше к ядру", !duo.isValid() && !kiting(unit)
            && unit.dst(world.build(10, 10)) < before - 20f, duo.isValid(), kiting(unit), where(unit));
    }

    private void ship(){
        Building duo = openMap(sea());
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(UnitTypes.bryde, 100, 35);
        unit.rotation = 180f;
        Watch w = watch(unit, duo, 1800);
        rig.ok("корабль: расстреливает двойку, не заходя под её огонь", w.firstKiting >= 0 && w.damage > 0f
            && w.closest >= edge(UnitTypes.bryde), w, where(unit));
    }

    private void seaSnipes(UnitType type, String name){
        Building duo = openMap(sea());
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(type, 96, 35);
        unit.rotation = 180f;
        Watch w = watch(unit, duo, 1800);
        rig.ok(name + ": расстреливает двойку, не заходя под её огонь", w.firstKiting >= 0 && w.damage > 0f
            && w.closest >= edge(type) && kiting(unit), w, where(unit));
        //самих снарядов тут хватает: дальше них (там достали бы одни осколки) без нужды не отходит
        rig.ok(name + ": стоит там, где достаёт самими снарядами",
            w.distance <= type.weapons.max(KiteTests::groundRange).range() + 4f, w);
    }

    private static float groundRange(Weapon weapon){
        return weapon.bullet.collidesGround && !weapon.noAttack ? weapon.range() : 0f;
    }

    /** «Град» достаёт на 235, самые дальние снаряды цирса - на 225: остаются только осколки. */
    private void burstSnipes(){
        openMap(sea());
        Building hail = durable(rig.turret(Blocks.hail, 60, 35, Items.graphite), 1e6f);
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(UnitTypes.cyerce, 96, 35);
        unit.rotation = 180f;
        Watch w = watch(unit, hail, 2400, Items.graphite);
        float range = ((Turret.TurretBuild)hail).range();
        float own = UnitTypes.cyerce.weapons.max(KiteTests::groundRange).range() + hail.block.size * tilesize / 2f;
        rig.ok("цирс бьёт «Град» осколками из-за пределов его огня", w.firstKiting >= 0 && kiting(unit)
            && w.closest >= range + unit.hitSize / 2f && w.distance > own + 8f && w.damage > 0f,
            w, "своими снарядами до", (int)own, where(unit));
        //урон идёт всё время, а не одной случайной очередью на подходе
        Watch more = watch(unit, hail, 900, Items.graphite);
        rig.ok("и урон не прекращается, пока он там стоит", more.damage > 200f && more.closest > own + 8f, more);
    }

    /** Держит корабль на месте: так видно, отрывается ли от него саппорт. */
    private Watch watchWard(Unit unit, Unit ward, float x, float y, Building turret, int ticks, int[] counts){
        Watch w = new Watch();
        for(int t = 0; t < ticks; t++){
            if(t % 60 == 0) Rig.fill(turret, Items.copper);
            ward.set(x, y);
            ward.vel.setZero();
            squads.tick();
            ward.set(x, y);
            if(kiting(unit)) counts[0]++;
            if(unit.controller() instanceof RampantGroundAI g && g.following()) counts[1]++;
            w.closest = Math.min(w.closest, unit.dst(turret));
        }
        w.distance = unit.dst(turret);
        return w;
    }

    private void wardNear(){
        Building duo = openMap(sea());
        squads.unlock(Tactic.kiting);
        Unit ward = squads.spawn(UnitTypes.sei, 96, 35);
        float x = ward.x, y = ward.y;
        Unit unit = squads.spawn(UnitTypes.bryde, 104, 35);
        unit.rotation = 180f;
        watchWard(unit, ward, x, y, duo, 600, new int[2]);
        int[] counts = new int[2];
        Watch w = watchWard(unit, ward, x, y, duo, 400, counts);
        rig.ok("брайд при опекаемом расстреливает турель рядом с ним", SquadTests.anchorOf(unit) == ward
            && counts[0] == 400 && w.closest >= edge(UnitTypes.bryde), counts[0], counts[1], w, where(unit));

        //опекаемый ушёл за поводок, но недалеко: начатое саппорт не бросает
        x = unit.x + KiteRules.leash + 25f;
        counts = new int[2];
        watchWard(unit, ward, x, y, duo, 200, counts);
        rig.ok("чуть дальше поводка позицию ещё держит", counts[0] == 200 && SquadTests.anchorOf(unit) == ward,
            counts[0], counts[1], (int)unit.dst(ward));

        x = unit.x + KiteRules.leash * 1.25f + 60f;
        float apart = x - unit.x;
        //решение принимается дважды в секунду
        watchWard(unit, ward, x, y, duo, 60, new int[2]);
        counts = new int[2];
        watchWard(unit, ward, x, y, duo, 240, counts);
        rig.ok("а за ушедшим далеко идёт следом", counts[0] == 0 && counts[1] > 0 && unit.dst(ward) < apart - 40f,
            counts[0], counts[1], (int)apart, (int)unit.dst(ward));
    }

    private void wardFar(){
        Building duo = openMap(sea());
        squads.unlock(Tactic.kiting);
        Unit ward = squads.spawn(UnitTypes.sei, 138, 35);
        float x = ward.x, y = ward.y;
        //отсюда брайд без опекаемого бьёт эту двойку (проверка «корабль»)
        Unit unit = squads.spawn(UnitTypes.bryde, 100, 35);
        unit.rotation = 0f;
        watchWard(unit, ward, x, y, duo, 90, new int[2]);
        boolean assigned = SquadTests.anchorOf(unit) == ward;
        float before = unit.dst(ward);
        int[] counts = new int[2];
        watchWard(unit, ward, x, y, duo, 400, counts);
        rig.ok("ради турели вдали от опекаемого брайд от него не уходит", assigned && counts[0] == 0
            && counts[1] > 0 && unit.dst(ward) < before - 40f,
            assigned, counts[0], counts[1], (int)before, (int)unit.dst(ward));
    }

    private void backsAway(){
        Building duo = openMap(null);
        squads.unlock(Tactic.kiting);
        //крепость появляется уже под огнём: 140 при дальности турели 160
        Unit unit = squads.spawn(UnitTypes.fortress, 60, 35);
        unit.set(duo.x + 140f, duo.y);
        Watch w = watch(unit, duo, 900);
        //до подмены ИИ (первые 30 тиков) юнит идёт к ядру, то есть на турель: сравниваем с началом обстрела
        rig.ok("оказавшись под огнём цели, отходит на свою дистанцию и бьёт оттуда",
            w.firstKiting >= 0 && w.distance >= edge(UnitTypes.fortress) && w.damage > 0f
                && w.closestKiting >= w.atStart - 4f, w, where(unit));
    }

    private void shipBacksAway(){
        Building duo = openMap(sea());
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(UnitTypes.bryde, 78, 35);
        unit.set(duo.x + 140f, duo.y);
        //носом на турель: пятиться корабль не умеет, а поедет вперёд - заедет ещё глубже
        unit.rotation = 180f;
        Watch w = watch(unit, duo, 1200);
        //несколько единиц - инерция от прежнего хода; поедь корабль носом вперёд, заехал бы на десятки
        rig.ok("корабль отходит, не заезжая при развороте глубже под огонь",
            w.firstKiting >= 0 && w.distance >= edge(UnitTypes.bryde)
                && w.closestKiting >= w.atStart - 8f, w, where(unit));
    }

    private void otherTurret(){
        Building duo = openMap(null);
        //вторая двойка накрывает всё место, откуда можно бить первую
        Building second = durable(rig.turret(Blocks.duo, 80, 35, Items.copper), 1e6f);
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(UnitTypes.fortress, 88, 35);
        Building[] both = {duo, second};
        boolean covered = false;
        for(int t = 0; t < 600; t++){
            if(t % 60 == 0) SquadTests.keepLoaded(both);
            squads.tick();
            if(unit.controller() instanceof RampantGroundAI g && g.kiteTarget() != null){
                Building aim = g.kiteTarget();
                Building other = aim == duo ? second : duo;
                if(unit.dst(other) < edge(UnitTypes.fortress) - 1f) covered = true;
            }
        }
        rig.ok("под огнём другой турели позицию не занимают", !covered, where(unit), kiting(unit));
    }

    private void tooShort(){
        Building duo = openMap(null);
        squads.unlock(Tactic.kiting);
        Unit scepter = squads.spawn(UnitTypes.scepter, 88, 35);
        Unit dagger = squads.spawn(UnitTypes.dagger, 88, 31);
        int kiting = 0;
        for(int t = 0; t < 300; t++){
            if(t % 60 == 0) Rig.fill(duo, Items.copper);
            squads.tick();
            if(kiting(scepter) || kiting(dagger)) kiting++;
        }
        rig.ok("недальнобойные так не воюют", kiting == 0, kiting);
    }

    private void futile(){
        Building duo = openMap(null);
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(UnitTypes.fortress, 88, 35);
        float start = unit.dst(world.build(10, 10));
        int started = -1, gaveUp = -1;
        for(int t = 0; t < 2400 && gaveUp < 0; t++){
            if(t % 60 == 0) Rig.fill(duo, Items.copper);
            //турель чинится быстрее, чем по ней попадают
            duo.health = duo.maxHealth;
            squads.tick();
            if(kiting(unit)){
                if(started < 0) started = t;
            }else if(started >= 0){
                gaveUp = t;
            }
        }
        rig.ok("турель, по которой нет толку, оставляют в покое",
            started >= 0 && gaveUp - started >= KiteRules.futileTicks && gaveUp - started < KiteRules.futileTicks + 400,
            started, gaveUp);
        int again = 0;
        for(int t = 0; t < 600; t++){
            duo.health = duo.maxHealth;
            squads.tick();
            if(kiting(unit)) again++;
        }
        rig.ok("и в ближайшее время к ней не возвращаются", again == 0 && unit.dst(world.build(10, 10)) < start,
            again, where(unit));
    }

    private void switchedOff(){
        Building duo = openMap(null);
        squads.unlock(Tactic.kiting);
        Unit unit = squads.spawn(UnitTypes.fortress, 88, 35);
        Watch w = watch(unit, duo, 600);
        boolean before = kiting(unit);
        Core.settings.put(Brain.setEnabled, false);
        squads.ticks(60);
        float then = unit.dst(world.build(10, 10));
        squads.ticks(240);
        rig.ok("выключили мод посреди обстрела - юнит идёт дальше как обычный", before && !kiting(unit)
            && unit.dst(world.build(10, 10)) < then - 20f, w, then, unit.dst(world.build(10, 10)));
        Core.settings.put(Brain.setEnabled, true);
    }
}
