package enginetest;

import arc.*;
import arc.func.*;
import arc.math.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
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
        Watch w = new Watch();
        float start = turret.health;
        for(int t = 0; t < ticks; t++){
            if(t % 60 == 0 && turret.isValid()) Rig.fill(turret, Items.copper);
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
