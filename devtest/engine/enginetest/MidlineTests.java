package enginetest;

import arc.*;
import arc.graphics.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.entities.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.type.weapons.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.logic.*;
import rampant.squad.*;
import rampant.util.*;

import static mindustry.Vars.*;

/** Середина строя: Клерой и Антикус идут не первыми, а Клерой всё так же сбивает снаряды. */
public class MidlineTests{
    /** Запас здоровья, чтобы по убыли мерить урон; «настоящее» здоровье юниту оставлено - по нему строй. */
    private static final float tough = 100000f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public MidlineTests(Rig rig){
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
            who();
            march();
            fight();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    private static class Party{
        final Seq<Unit> front = new Seq<>(), middle = new Seq<>();
        Building core;

        /** Сколько передних ближе к ядру, чем этот юнит. */
        int ahead(Unit unit){
            int count = 0;
            for(Unit other : front) count += other.dst(core) < unit.dst(core) ? 1 : 0;
            return count;
        }

        float mean(Seq<Unit> units){
            float sum = 0f;
            for(Unit unit : units) sum += unit.dst(core);
            return sum / units.size;
        }

        /** На сколько самый отставший из середины дальше от ядра, чем самый задний из передних. */
        float tail(){
            float rear = 0f, last = 0f;
            for(Unit unit : front) rear = Math.max(rear, unit.dst(core));
            for(Unit unit : middle) last = Math.max(last, unit.dst(core));
            return last - rear;
        }

        boolean together(){
            Squad squad = SquadTests.squadOf(front.first());
            if(squad == null) return false;
            for(Unit unit : front){
                if(SquadTests.squadOf(unit) != squad) return false;
            }
            for(Unit unit : middle){
                if(SquadTests.squadOf(unit) != squad) return false;
            }
            return true;
        }
    }

    private Unit spawn(UnitType type, int x, int y){
        Unit unit = squads.spawn(type, x, y);
        unit.maxHealth = type.health;
        unit.health = tough;
        return unit;
    }

    private void who(){
        rig.ok("орудие Клероя, сбивающее снаряды, распознано по характеристикам",
            Arms.pointDefense(UnitTypes.cleroi) > 80f && Arms.pointDefense(UnitTypes.anthicus) == 0f
                && Arms.pointDefense(UnitTypes.merui) == 0f && Arms.pointDefense(UnitTypes.tecta) == 0f,
            Arms.pointDefense(UnitTypes.cleroi));

        Seq<String> chosen = new Seq<>();
        rig.map(60, 60);
        for(UnitType type : content.units()){
            if(type.flying || type.naval || type.internal || type.playerControllable == false) continue;
            if(MidlineRules.member(false, Arms.pointDefense(type), Arms.groundRange(type))) chosen.add(type.name);
        }
        chosen.sort();
        rig.ok("в середину строя из наземных идут Клерой и Антикус (и дальнобойные гиганты)",
            chosen.contains("cleroi") && chosen.contains("anthicus") && !chosen.contains("merui")
                && !chosen.contains("tecta") && !chosen.contains("fortress") && !chosen.contains("stell"),
            chosen);
    }

    // --- марш по пустой дороге ---

    private static class March{
        /** Доля замеров, где за юнитом из середины впереди хотя бы половина передних. */
        float placed;
        float travelled, tail;
        boolean together;

        @Override
        public String toString(){
            return "на месте " + Math.round(placed * 100f) + "% передние прошли " + (int)travelled
                + " отставание до " + (int)tail + (together ? "" : " РАЗВАЛИЛИСЬ");
        }
    }

    /** Середина стартует впереди: без тактики медлительные Спирокты так и плелись бы позади. */
    private March march(Tactic unlock){
        rig.map(460, 60);
        Party party = new Party();
        party.core = squads.core();
        squads.unlock(unlock);
        Mathf.rand.setSeed(7);
        party.middle.add(spawn(UnitTypes.cleroi, 410, 9), spawn(UnitTypes.cleroi, 410, 17));
        party.middle.add(spawn(UnitTypes.anthicus, 414, 13), spawn(UnitTypes.anthicus, 415, 20));
        for(int i = 0; i < 4; i++) party.front.add(spawn(UnitTypes.spiroct, 420 + (i / 2) * 3, 9 + (i % 2) * 7));

        for(int t = 0; t < 900; t++) squads.tick();
        March result = new March();
        result.together = true;
        float before = party.mean(party.front);
        int good = 0, samples = 0;
        for(int t = 0; t < 1800; t++){
            squads.tick();
            for(Unit unit : party.middle){
                samples++;
                if(party.ahead(unit) * 2 >= party.front.size) good++;
            }
            result.tail = Math.max(result.tail, party.tail());
            result.together &= party.together();
        }
        result.placed = good / (float)samples;
        result.travelled = before - party.mean(party.front);
        return result;
    }

    private void march(){
        //Спирокт - тоже на лапах (в один отряд сходятся только ходящие одинаково) и медленнее всей середины
        March plain = march(Tactic.vanguard), formed = march(Tactic.midline);
        rig.ok("на марше без тактики Клерои и Антикусы убегают вперёд медлительных своих", plain.together
            && plain.placed < 0.3f, plain);
        rig.ok("с тактикой они идут в середине", formed.placed > 0.8f, formed);
        rig.ok("отряд не разваливается, а середина не отстаёт от задних", formed.together
            && formed.tail < MidlineRules.reach, formed);
        //передним уступают дорогу, а не придерживают их
        rig.ok("передние идут так же быстро", formed.travelled > plain.travelled * 0.9f,
            (int)formed.travelled, (int)plain.travelled);
    }

    // --- под огнём ---

    private static class Fight{
        int shots, done = -1;
        float cleroi, anthicus, front;
        float exposed;
        String left = "";

        @Override
        public String toString(){
            return "перехватов " + shots + " урон: клерои " + (int)cleroi + " антикусы " + (int)anthicus
                + " передние " + (int)front + " турели сбиты за " + done + " первым под огнём " + Math.round(exposed * 100f)
                + "% " + left;
        }
    }

    /** Где стоит ряд турелей: сразу перед ядром, так что драться с ними приходится всему отряду. */
    private static final int line = 20;

    /**
     * Узкая карта, поперёк - ряд турелей: обойти нельзя, только пробиваться. Урон считается, пока стоит
     * хоть одна.
     */
    private Fight fight(Tactic unlock, int seed){
        rig.map(140, 32);
        Party party = new Party();
        party.core = squads.core();
        squads.unlock(unlock);
        Seq<Building> turrets = new Seq<>();
        for(int i = 0; i < 4; i++){
            Building turret = rig.turret(Blocks.salvo, line, 4 + i * 8, Items.copper);
            turret.maxHealth = turret.health = 4000f;
            turrets.add(turret);
        }
        Mathf.rand.setSeed(seed);
        party.middle.add(spawn(UnitTypes.cleroi, 88, 9), spawn(UnitTypes.cleroi, 88, 21));
        party.middle.add(spawn(UnitTypes.anthicus, 92, 13), spawn(UnitTypes.anthicus, 92, 25));
        for(int i = 0; i < 6; i++) party.front.add(spawn(UnitTypes.merui, 98 + (i / 3) * 3, 8 + (i % 3) * 7));

        Fight result = new Fight();
        Seq<PointDefenseWeapon> guns = new Seq<>();
        Seq<Effect> beams = new Seq<>();
        Effect counter = new Effect(1f, e -> {}){
            @Override
            public void at(float x, float y, float rotation, Color color, Object data){
                result.shots++;
            }
        };
        for(var weapon : UnitTypes.cleroi.weapons){
            if(weapon instanceof PointDefenseWeapon gun){
                guns.add(gun);
                beams.add(gun.beamEffect);
                gun.beamEffect = counter;
            }
        }
        int exposedSamples = 0, firstSamples = 0;
        try{
            for(int t = 0; t < 5400 && result.done < 0; t++){
                for(Building turret : turrets){
                    if(turret.isValid()) Rig.fill(turret, Items.copper);
                }
                squads.tick();
                for(Unit unit : party.middle){
                    if(unit.type != UnitTypes.cleroi) continue;
                    //«под огнём» - в радиусе турелей, пока линия ещё впереди
                    float gap = unit.x - line * tilesize;
                    if(gap < 0f || gap > ((Turret)Blocks.salvo).range) continue;
                    exposedSamples++;
                    boolean first = true;
                    for(Unit other : party.front) first &= other.x >= unit.x;
                    if(first) firstSamples++;
                }
                if(!turrets.contains(Building::isValid)) result.done = t;
            }
        }finally{
            for(int i = 0; i < guns.size; i++) guns.get(i).beamEffect = beams.get(i);
        }
        for(Unit unit : party.middle){
            if(unit.type == UnitTypes.cleroi) result.cleroi += tough - unit.health;
            else result.anthicus += tough - unit.health;
        }
        for(Unit unit : party.front) result.front += tough - unit.health;
        result.exposed = exposedSamples == 0 ? 0f : firstSamples / (float)exposedSamples;
        int alive = turrets.count(Building::isValid);
        if(alive > 0) result.left = "уцелело турелей " + alive;
        return result;
    }

    private void fight(){
        int shots = 0, plainShots = 0;
        float cleroi = 0f, plainCleroi = 0f, all = 0f, plainAll = 0f;
        boolean unexposed = true, inTime = true;
        Seq<String> odd = new Seq<>();
        for(int seed : new int[]{7, 11, 23, 31, 43, 57, 61, 73, 89, 97}){
            Fight plain = fight(Tactic.vanguard, seed), formed = fight(Tactic.midline, seed);
            boolean safe = formed.exposed < 0.05f && plain.exposed > 0.08f;
            boolean quick = formed.done >= 0 && plain.done >= 0 && formed.done < plain.done * 1.15f;
            if(!safe || !quick) odd.add("(" + seed + ") тактика: " + formed + " / без неё: " + plain);
            unexposed &= safe;
            inTime &= quick;
            shots += formed.shots;
            plainShots += plain.shots;
            cleroi += formed.cleroi;
            plainCleroi += plain.cleroi;
            all += formed.cleroi + formed.anthicus + formed.front;
            plainAll += plain.cleroi + plain.anthicus + plain.front;
        }
        rig.ok("под огнём Клерой не идёт на турели первым", unexposed, odd);
        rig.ok("турели сбиты не намного позже", inTime, odd);
        //урон и перехваты одного боя сильно гуляют от запуска к запуску - сравниваются суммы по всем боям
        rig.ok("Клероям достаётся меньше", cleroi < plainCleroi * 0.95f, (int)cleroi, (int)plainCleroi);
        rig.ok("из середины Клерои сбивают почти столько же снарядов", shots >= plainShots * 0.85f, shots, plainShots);
        rig.ok("отряд в целом получает не больше урона (в пределах разброса)", all < plainAll * 1.1f, (int)all,
            (int)plainAll);
    }
}
