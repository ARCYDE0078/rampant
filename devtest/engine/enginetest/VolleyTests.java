package enginetest;

import arc.*;
import arc.func.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.type.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Залпы: вороны, стоящие рядом, придерживают огонь и бьют все в один тик. */
public class VolleyTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;
    private Building duo;

    public VolleyTests(Rig rig){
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
            together();
            chain();
            lone();
            apart();
            noTarget();
            disarmed();
            patience();
            otherGuns();
            switchedOff();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    /** Открытая карта с живучей двойкой посередине. */
    private void open(Tactic upTo){
        rig.map(150, 70);
        squads.core();
        duo = rig.turret(Blocks.duo, 60, 35, Items.copper);
        duo.maxHealth = duo.health = 1e6f;
        squads.unlock(upTo);
    }

    /** Стрелок лицом к двойке, пока с запертым орудием (см. arm). */
    private Unit gunner(UnitType type, int tx, int ty){
        Unit unit = squads.spawn(type, tx, ty);
        unit.rotation = unit.angleTo(duo);
        reload(unit, 100000f);
        return unit;
    }

    private static void reload(Unit unit, float value){
        for(WeaponMount mount : unit.mounts) mount.reload = value;
    }

    /**
     * Даёт стрелкам освоиться и отпирает орудия: новичков мод забирает под свой ИИ не сразу, и до того
     * обычный ИИ успел бы выстрелить сам по себе.
     *
     * @param reloads сколько кому ещё перезаряжаться: так им сбивают строй
     */
    private void arm(Unit[] units, float... reloads){
        for(int t = 0; t < 90; t++) squads.tick();
        for(int i = 0; i < units.length; i++){
            if(!(units[i].controller() instanceof RampantGroundAI)){
                throw new IllegalStateException("мод не забрал стрелка " + i);
            }
            reload(units[i], reloads[i]);
        }
    }

    private static int total(Unit unit){
        int sum = 0;
        for(WeaponMount mount : unit.mounts) sum += mount.totalShots;
        return sum;
    }

    /**
     * Крутит тики и записывает, на каких тиках каждый открывал огонь.
     *
     * @param after что сделать после тика (получает его номер), или null
     */
    private IntSeq[] record(int ticks, Intc after, Unit... units){
        IntSeq[] shots = new IntSeq[units.length];
        int[] last = new int[units.length];
        for(int i = 0; i < units.length; i++){
            shots[i] = new IntSeq();
            last[i] = total(units[i]);
        }
        for(int t = 0; t < ticks; t++){
            if(t % 60 == 0) Rig.fill(duo, Items.copper);
            squads.tick();
            for(int i = 0; i < units.length; i++){
                int now = total(units[i]);
                if(now > last[i]) shots[i].add(t);
                last[i] = now;
            }
            if(after != null) after.get(t);
        }
        return shots;
    }

    private static String show(IntSeq[] shots){
        StringBuilder out = new StringBuilder();
        for(IntSeq s : shots) out.append(' ').append(s.toString());
        return out.toString();
    }

    /** Все стреляли не меньше min раз и всякий раз в один и тот же тик. */
    private static boolean inStep(IntSeq[] shots, int min){
        for(IntSeq s : shots){
            if(s.size < min || s.size != shots[0].size) return false;
            for(int i = 0; i < s.size; i++){
                if(s.get(i) != shots[0].get(i)) return false;
            }
        }
        return true;
    }

    /** Первые выстрелы всех разнесены не меньше чем на столько тиков. */
    private static boolean scattered(IntSeq[] shots, int gap){
        for(int i = 0; i < shots.length; i++){
            for(int j = i + 1; j < shots.length; j++){
                if(shots[i].isEmpty() || shots[j].isEmpty() || Math.abs(shots[i].first() - shots[j].first()) < gap){
                    return false;
                }
            }
        }
        return true;
    }

    // --- проверки ---

    private IntSeq[] three(Tactic upTo, int spacing){
        open(upTo);
        Unit first = gunner(UnitTypes.corvus, 104, 35 - spacing), second = gunner(UnitTypes.corvus, 104, 35),
            third = gunner(UnitTypes.corvus, 104, 35 + spacing);
        arm(new Unit[]{first, second, third}, 0f, 120f, 240f);
        //после первого залпа строй снова сбивается: придержать должно и во второй раз
        boolean[] spoiled = {false};
        return record(1500, t -> {
            if(!spoiled[0] && total(third) > 0 && third.mounts[0].reload < 300f){
                spoiled[0] = true;
                second.mounts[0].reload += 100f;
            }
        }, first, second, third);
    }

    private void together(){
        IntSeq[] plain = three(Tactic.kiting, 8);
        rig.ok("без тактики вороны стреляют кто когда", scattered(plain, 60), show(plain));
        IntSeq[] volley = three(Tactic.volley, 8);
        rig.ok("с тактикой вороны рядом бьют в один тик, залп за залпом", inStep(volley, 3), show(volley));
        //держат огонь ровно до готовности последнего: он освободился бы на 240-м тике
        rig.ok("первый залп - как только зарядился последний", volley[0].size > 0
            && volley[0].first() >= 235 && volley[0].first() <= 260, show(volley));
        //сбитый на 100 тиков отодвигает на них и следующий залп, но не дольше
        int gap = volley[0].size > 1 ? volley[0].get(1) - volley[0].first() : 0;
        rig.ok("сбитого во второй раз тоже дожидаются", gap >= 445 && gap <= 465, gap);
    }

    private void chain(){
        //крайние в 320 друг от друга - залп общий только через среднего
        IntSeq[] shots = three(Tactic.volley, 20);
        rig.ok("цепочка воронов бьёт общим залпом", inStep(shots, 3), show(shots));
    }

    private IntSeq alone(Tactic upTo){
        open(upTo);
        Unit unit = gunner(UnitTypes.corvus, 104, 35);
        arm(new Unit[]{unit}, 0f);
        return record(1500, null, unit)[0];
    }

    private void lone(){
        IntSeq plain = alone(Tactic.kiting), volley = alone(Tactic.volley);
        boolean same = plain.size >= 3 && volley.size == plain.size;
        //решение принимается раз в кадр - на выстрел уходит не больше пары тиков
        for(int i = 0; same && i < plain.size; i++){
            same = volley.get(i) - plain.get(i) <= 2 * (i + 1) + 1;
        }
        rig.ok("одинокий ворон никого не ждёт", same, plain, volley);
    }

    private void apart(){
        open(Tactic.volley);
        Unit first = gunner(UnitTypes.corvus, 104, 8), second = gunner(UnitTypes.corvus, 104, 62);
        arm(new Unit[]{first, second}, 0f, 200f);
        IntSeq[] shots = record(900, null, first, second);
        rig.ok("далёкие друг от друга не ждут", first.dst(second) > VolleyRules.link && scattered(shots, 150)
            && shots[0].first() < 60, (int)first.dst(second), show(shots));
    }

    private void noTarget(){
        open(Tactic.volley);
        Unit shooter = gunner(UnitTypes.corvus, 109, 35), idle = gunner(UnitTypes.corvus, 132, 35);
        float x = idle.x, y = idle.y;
        arm(new Unit[]{shooter, idle}, 0f, 200f);
        idle.set(x, y);
        //второй рядом, но дальше своей дальности от всех целей
        IntSeq[] shots = record(900, t -> {
            idle.set(x, y);
            idle.vel.setZero();
        }, shooter, idle);
        rig.ok("тот, кому не во что стрелять, соседа не держит", shooter.dst(idle) <= VolleyRules.link
            && shots[1].isEmpty() && shots[0].size >= 2 && shots[0].first() < 60,
            (int)shooter.dst(idle), show(shots));
    }

    private void disarmed(){
        open(Tactic.volley);
        Unit shooter = gunner(UnitTypes.corvus, 104, 31), broken = gunner(UnitTypes.corvus, 104, 39);
        broken.apply(StatusEffects.disarmed, 100000f);
        arm(new Unit[]{shooter, broken}, 0f, 0f);
        broken.rotation = 0f;
        IntSeq[] shots = record(900, t -> broken.rotation = 0f, shooter, broken);
        rig.ok("обезоруженного не ждут", shots[1].isEmpty() && shots[0].size >= 2 && shots[0].first() < 60,
            show(shots));
    }

    private void patience(){
        open(Tactic.volley);
        Unit shooter = gunner(UnitTypes.corvus, 104, 31), lost = gunner(UnitTypes.corvus, 104, 39);
        arm(new Unit[]{shooter, lost}, 0f, 0f);
        lost.rotation = 0f;
        //смотрит всё время в другую сторону: довернуться и выстрелить ему не дают
        IntSeq[] shots = record(1500, t -> lost.rotation = 0f, shooter, lost);
        float patience = VolleyRules.patience(UnitTypes.corvus.weapons.first().reload);
        rig.ok("не дождавшись отставшего, стреляет без него", shots[1].isEmpty() && shots[0].size >= 2
            && shots[0].first() >= patience - 5f && shots[0].first() <= patience + 90f, (int)patience, show(shots));
    }

    private int fortressShots(Tactic upTo){
        open(upTo);
        Unit corvus = gunner(UnitTypes.corvus, 105, 35), fortress = gunner(UnitTypes.fortress, 87, 35);
        arm(new Unit[]{corvus, fortress}, 200f, 0f);
        return record(900, null, corvus, fortress)[1].size;
    }

    private void otherGuns(){
        int plain = fortressShots(Tactic.kiting), volley = fortressShots(Tactic.volley);
        rig.ok("обычные орудия рядом с вороном никого не ждут", plain >= 8 && Math.abs(plain - volley) <= 1,
            plain, volley);
    }

    private void switchedOff(){
        open(Tactic.volley);
        Unit shooter = gunner(UnitTypes.corvus, 104, 31), late = gunner(UnitTypes.corvus, 104, 39);
        arm(new Unit[]{shooter, late}, 0f, 300f);
        IntSeq[] held = record(120, null, shooter, late);
        Core.settings.put(Brain.setEnabled, false);
        IntSeq[] freed = record(90, null, shooter, late);
        Core.settings.put(Brain.setEnabled, true);
        rig.ok("выключили мод посреди ожидания - огонь больше не держат", held[0].isEmpty() && freed[0].size == 1
            && freed[1].isEmpty(), show(held), "->", show(freed));
    }
}
