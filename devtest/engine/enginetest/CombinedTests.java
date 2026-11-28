package enginetest;

import arc.*;
import arc.struct.*;
import arc.util.*;
import mindustry.content.*;
import mindustry.gen.*;
import mindustry.type.*;
import rampant.*;
import rampant.logic.*;
import rampant.squad.*;

/** Земля и воздух вместе: пока турели заняты одной половиной войска, другая не мешкает. */
public class CombinedTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;
    private Building[] turrets;
    /** Кого держим на месте: так получаются отставшие и те, кто сидит под огнём. */
    private final Seq<Unit> pinned = new Seq<>();
    private final FloatSeq pins = new FloatSeq();

    public CombinedTests(Rig rig){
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
            opportunity();
            lonely();
            airWaits();
            hurt();
            together();
        }finally{
            pinned.clear();
            pins.clear();
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    /** Стена с проходом и турели за ней по всей высоте карты: ни по земле, ни по воздуху их не обойти. */
    private void begin(Tactic upTo){
        pinned.clear();
        pins.clear();
        Building[] gap = squads.chokeMap(false);
        int[] rows = {3, 11, 19, 25, 45, 51, 59, 66};
        turrets = new Building[gap.length + rows.length];
        System.arraycopy(gap, 0, turrets, 0, gap.length);
        for(int i = 0; i < rows.length; i++){
            Building duo = rig.turret(Blocks.duo, 50, rows[i], Items.copper);
            duo.maxHealth = duo.health = 1e9f;
            turrets[gap.length + i] = duo;
        }
        squads.core();
        squads.unlock(upTo);
    }

    private Seq<Unit> group(UnitType type, int count, int tx, int ty){
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < count; i++) units.add(squads.spawn(type, tx + i * 3, ty + i % 2 * 2));
        return units;
    }

    private Seq<Unit> pin(Seq<Unit> units){
        for(Unit unit : units){
            pinned.add(unit);
            pins.add(unit.x, unit.y);
        }
        return units;
    }

    private void tick(int t){
        if(t % 60 == 0) SquadTests.keepLoaded(turrets);
        hold();
        squads.tick();
        hold();
    }

    private void hold(){
        for(int i = 0; i < pinned.size; i++){
            Unit unit = pinned.get(i);
            unit.set(pins.get(i * 2), pins.get(i * 2 + 1));
            unit.vel.setZero();
        }
    }

    /** Когда отряд начал копиться и когда ударил, тиками от начала. */
    private static class Course{
        int gather = -1, assault = -1;

        void watch(Unit unit, int t){
            Squad squad = SquadTests.squadOf(unit);
            if(squad == null) return;
            if(gather < 0 && squad.state() == Squad.State.gather) gather = t;
            if(assault < 0 && gather >= 0 && squad.state() == Squad.State.assault) assault = t;
        }

        int waited(){
            return gather < 0 || assault < 0 ? -1 : assault - gather;
        }

        @Override
        public String toString(){
            return "gather=" + gather + " assault=" + assault;
        }
    }

    /** Следит за обоими отрядами, пока те, за кем следят, не ударят. */
    private void watch(int limit, @Nullable Unit first, Course a, @Nullable Unit second, Course b){
        for(int t = 0; t < limit; t++){
            tick(t);
            if(first != null) a.watch(first, t);
            if(second != null) b.watch(second, t);
            if((first == null || a.assault >= 0) && (second == null || b.assault >= 0)) return;
        }
    }

    /** Наземные уже сидят под огнём: авиации хватает половины звеньев. */
    private void opportunity(){
        int usual = halfAir(Tactic.pincers, true);
        int seized = halfAir(Tactic.combined, true);
        rig.ok("турели заняты наземными: авиация бьёт, как только подошла половина",
            usual > SquadRules.rallyTimeout - 90f && seized >= 0 && seized < 400, "обычно", usual, "вместе", seized);
        int quiet = halfAir(Tactic.combined, false);
        rig.ok("без наземных - ждёт отставших как обычно", quiet > SquadRules.rallyTimeout - 90f
            && quiet < SquadRules.rallyTimeout + 120f, quiet);
    }

    /** @return сколько тиков копились звенья, половина которых никогда не подойдёт */
    private int halfAir(Tactic upTo, boolean ground){
        begin(upTo);
        if(ground) pin(group(UnitTypes.dagger, 4, 54, 34));
        Seq<Unit> flyers = group(UnitTypes.flare, 3, 90, 34);
        pin(group(UnitTypes.flare, 3, 101, 40));
        Course air = new Course();
        watch(2400, flyers.get(0), air, null, null);
        return air.waited();
    }

    /** Одна половина войска без другой ведёт себя как раньше. */
    private void lonely(){
        int usual = fullAir(Tactic.pincers);
        int alone = fullAir(Tactic.combined);
        rig.ok("без второй половины ничего не меняется", usual >= 0 && alone >= 0 && Math.abs(alone - usual) < 60,
            usual, alone);
    }

    private int fullAir(Tactic upTo){
        begin(upTo);
        Seq<Unit> flyers = group(UnitTypes.flare, 6, 90, 34);
        Course air = new Course();
        watch(2400, flyers.get(0), air, null, null);
        return air.waited();
    }

    /** Наземные где-то идут и под огонь не лезут: авиация ждёт их, но не дольше положенного. */
    private void airWaits(){
        int usual = beside(Tactic.pincers);
        int paired = beside(Tactic.combined);
        rig.ok("собранная авиация ждёт наземных, но не дольше положенного", usual >= 0
            && paired > usual + CombinedRules.patience - 120f && paired < usual + CombinedRules.patience + 120f,
            "обычно", usual, "вместе", paired);
    }

    private int beside(Tactic upTo){
        begin(upTo);
        pin(group(UnitTypes.dagger, 4, 90, 22));
        Seq<Unit> flyers = group(UnitTypes.flare, 6, 90, 34);
        Course air = new Course();
        watch(4000, flyers.get(0), air, null, null);
        return air.waited();
    }

    /** По ждущей авиации попали - ждать дальше некогда. */
    private void hurt(){
        begin(Tactic.combined);
        pin(group(UnitTypes.dagger, 4, 90, 22));
        Seq<Unit> flyers = group(UnitTypes.flare, 6, 90, 34);
        //здоровье конечное с самого начала: переписанное посреди сбора отряд принял бы за потери
        for(Unit unit : flyers) unit.maxHealth = unit.health = 1000f;
        Course air = new Course();
        int struck = -1;
        for(int t = 0; t < 2400 && air.assault < 0; t++){
            tick(t);
            air.watch(flyers.get(0), t);
            if(struck < 0 && air.gather >= 0 && t >= air.gather + 600){
                struck = t;
                for(Unit unit : flyers) unit.health -= 500f;
            }
        }
        rig.ok("под огнём ждать вторую половину перестают", struck >= 0 && air.assault >= struck
            && air.assault - struck < 60, air, struck);
    }

    /** Обе половины здесь и могут собраться: наземные идут первыми, авиация - следом за ними. */
    private void together(){
        begin(Tactic.combined);
        Seq<Unit> daggers = group(UnitTypes.dagger, 8, 80, 35);
        Seq<Unit> flyers = group(UnitTypes.flare, 6, 90, 34);
        Course ground = new Course(), air = new Course();
        watch(4000, daggers.get(0), ground, flyers.get(0), air);
        rig.ok("друг друга не пересиживают", ground.waited() >= 0 && air.waited() >= 0
            && ground.waited() < SquadRules.rallyTimeout + 120f && air.waited() < CombinedRules.patience, ground, air);
        rig.ok("авиация идёт следом за наземными", air.assault >= ground.assault
            && air.assault - ground.assault < 600, ground, air);
    }
}
