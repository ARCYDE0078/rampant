package enginetest;

import arc.*;
import arc.math.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Смена передовой: раненый уходит за спину лекаря, а здоровые идут дальше. Здоровье у юнитов здесь
 * настоящее: от него зависит, годится ли лекарь.
 */
public class RotationTests{
    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;
    private Building core;
    /** Кого держим на месте и кому не даём ни вылечиться, ни умереть. */
    private final Seq<Unit> pinned = new Seq<>(), wounded = new Seq<>();
    private final FloatSeq pins = new FloatSeq();
    private Building[] turrets = {};
    private int clock;
    /** Кого из прибитых слегка переставлять, чтобы сторож застревания не счёл его застрявшим. */
    private Unit restless;

    public RotationTests(Rig rig){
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
            turns();
            without();
            noRelief();
            picky();
            shield();
            stalls();
            medicDies();
            backsOff();
            survives();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    // --- приёмы ---

    private void begin(Tactic upTo){
        pinned.clear();
        pins.clear();
        wounded.clear();
        turrets = new Building[0];
        clock = 0;
        restless = null;
        rig.map(180, 60);
        core = squads.core();
        squads.unlock(upTo);
    }

    private static Unit real(UnitType type, int tx, int ty){
        return type.spawn(Team.crux, tx * tilesize, ty * tilesize);
    }

    /** Бессмертный товарищ, который принимает огонь на себя. */
    private static Unit sturdy(UnitType type, int tx, int ty){
        Unit unit = real(type, tx, ty);
        unit.health = 1e9f;
        return unit;
    }

    private static void hurt(Unit unit){
        unit.health = unit.maxHealth * 0.3f;
    }

    private void pin(Unit... units){
        for(Unit unit : units){
            pinned.add(unit);
            pins.add(unit.x, unit.y);
        }
    }

    private void hold(){
        for(int i = 0; i < pinned.size; i++){
            Unit unit = pinned.get(i);
            float shift = unit == restless ? (clock / 60 % 3 - 1) * 16f : 0f;
            unit.set(pins.get(i * 2), pins.get(i * 2 + 1) + shift);
            unit.vel.setZero();
        }
        for(Unit unit : wounded) hurt(unit);
    }

    private void tick(){
        if(clock++ % 60 == 0) SquadTests.keepLoaded(turrets);
        hold();
        squads.tick();
        hold();
    }

    private void ticks(int count){
        for(int i = 0; i < count; i++) tick();
    }

    private static Unit medic(Unit unit){
        return unit.controller() instanceof SquadMember owner ? owner.member().medic() : null;
    }

    private static boolean mending(Unit unit){
        return unit.controller() instanceof RampantGroundAI ai && ai.mending();
    }

    private static boolean attending(Unit unit){
        return unit.controller() instanceof RampantGroundAI ai && ai.attending();
    }

    /** Насколько первый ближе второго к ядру игрока. */
    private float ahead(Unit unit, Unit other){
        return other.dst(core) - unit.dst(core);
    }

    private static String share(Unit unit){
        return Mathf.round(unit.health / unit.maxHealth * 100f) + "%";
    }

    // --- наборы ---

    private void turns(){
        begin(Tactic.rotation);
        Unit patient = real(UnitTypes.dagger, 140, 30), nova = real(UnitTypes.nova, 142, 30);
        Unit first = real(UnitTypes.dagger, 140, 34), second = real(UnitTypes.dagger, 141, 27);
        ticks(30);
        hurt(patient);
        ticks(30);
        rig.ok("раненого берёт к себе лекарь, здоровых - нет", medic(patient) == nova && medic(first) == null
            && medic(second) == null, share(patient));

        ticks(120);
        float novaFrom = nova.x, firstFrom = first.x;
        int behind = 0, waited = 0, near = 0;
        for(int t = 0; t < 600; t++){
            tick();
            if(mending(patient) && ahead(patient, nova) < 0f) behind++;
            if(attending(nova)) waited++;
            if(patient.dst(nova) <= Rotation.reach(UnitTypes.nova)) near++;
        }
        rig.ok("раненый держится за спиной лекаря и в радиусе лечения", behind > 570 && near == 600,
            "позади", behind, "в радиусе", near);
        rig.ok("лекарь его дожидается", waited == 600 && Math.abs(nova.x - novaFrom) < 24f,
            "ждал", waited, "сдвинулся", Mathf.round(novaFrom - nova.x));
        rig.ok("а здоровые идут дальше", firstFrom - first.x > 200f, Mathf.round(firstFrom - first.x));
        rig.ok("опекуны с раненым не остаются", SquadTests.anchorOf(nova) != patient);

        int healed = -1;
        for(int t = 0; t < 1600 && healed < 0; t++){
            tick();
            if(medic(patient) == null) healed = t;
        }
        rig.ok("подлечившись, раненый возвращается в строй", healed >= 0
            && patient.health >= patient.maxHealth * RotationRules.recoveredShare - 1f, healed, share(patient));
        float from = patient.x;
        ticks(240);
        rig.ok("и снова идёт вперёд, а лекаря никто не держит", !mending(patient) && !attending(nova)
            && from - patient.x > 60f, Mathf.round(from - patient.x));
    }

    private void without(){
        begin(Tactic.retreat);
        Unit patient = real(UnitTypes.dagger, 140, 30), nova = real(UnitTypes.nova, 142, 30);
        Unit first = real(UnitTypes.dagger, 140, 34);
        ticks(30);
        hurt(patient);
        float patientFrom = patient.x, firstFrom = first.x;
        boolean ever = false;
        for(int t = 0; t < 600; t++){
            tick();
            ever |= medic(patient) != null || mending(patient) || attending(nova);
        }
        rig.ok("без тактики раненый идёт вместе со всеми", !ever
            && patientFrom - patient.x > (firstFrom - first.x) * 0.7f,
            Mathf.round(patientFrom - patient.x), Mathf.round(firstFrom - first.x));
    }

    private void noRelief(){
        begin(Tactic.rotation);
        Unit patient = real(UnitTypes.dagger, 140, 30), nova = real(UnitTypes.nova, 142, 30);
        hurt(patient);
        pin(patient, nova);
        ticks(120);
        rig.ok("некому принять огонь - раненый не отходит", medic(patient) == null && !attending(nova));

        Unit other = real(UnitTypes.dagger, 140, 34);
        hurt(other);
        pin(other);
        ticks(60);
        rig.ok("раненый раненому не смена", medic(patient) == null && medic(other) == null);

        Unit fresh = real(UnitTypes.dagger, 140, 26);
        pin(fresh);
        ticks(60);
        rig.ok("со здоровым рядом отходят оба раненых", medic(patient) == nova && medic(other) == nova);
    }

    private void picky(){
        begin(Tactic.rotation);
        Unit fortress = real(UnitTypes.fortress, 140, 30), small = real(UnitTypes.dagger, 140, 35);
        Unit nova = real(UnitTypes.nova, 143, 32), fresh = real(UnitTypes.dagger, 140, 25);
        hurt(fortress);
        hurt(small);
        pin(fortress, small, nova, fresh);
        ticks(90);
        rig.ok("одна нова крепости не лекарь, а кинжалу - лекарь", medic(fortress) == null && medic(small) == nova);
    }

    private void shield(){
        begin(Tactic.rotation);
        Unit patient = real(UnitTypes.dagger, 143, 30), pulsar = real(UnitTypes.pulsar, 140, 30);
        Unit fresh = real(UnitTypes.dagger, 140, 34);
        hurt(patient);
        pin(patient, pulsar, fresh);
        ticks(45);
        boolean went = medic(patient) == pulsar;
        int released = -1;
        for(int t = 0; t < 900 && released < 0; t++){
            tick();
            if(medic(patient) == null) released = t;
        }
        float cover = Rotation.shielding(UnitTypes.pulsar);
        rig.ok("под щит пульсара отходят и возвращаются, когда щит полон", went && released >= 0
            && patient.shield >= cover - 0.5f && patient.health < patient.maxHealth * 0.4f,
            went, released, "щит", Mathf.round(patient.shield), share(patient));
        ticks(300);
        rig.ok("под полным щитом снова не отходят", medic(patient) == null);
    }

    private void stalls(){
        begin(Tactic.rotation);
        Unit patient = real(UnitTypes.dagger, 143, 30), nova = real(UnitTypes.nova, 140, 30);
        Unit fresh = real(UnitTypes.dagger, 140, 34);
        wounded.add(patient);
        restless = patient;
        pin(patient, nova, fresh);
        ticks(30);
        boolean went = medic(patient) == nova;
        int gaveUp = -1;
        for(int t = 0; t < 1200 && gaveUp < 0; t++){
            tick();
            if(medic(patient) == null) gaveUp = t;
        }
        rig.ok("лечение не идёт - раненый бросает ждать", went && gaveUp > RotationRules.stallTicks - 60f
            && gaveUp < RotationRules.stallTicks + 60f, went, gaveUp);
        int again = -1;
        for(int t = 0; t < 3300 && again < 0; t++){
            tick();
            if(medic(patient) != null) again = t;
        }
        rig.ok("и снова пробует не сразу", again > RotationRules.cooldown - 60f
            && again < RotationRules.cooldown + 60f, again);
    }

    private void medicDies(){
        begin(Tactic.rotation);
        Unit patient = real(UnitTypes.dagger, 143, 30), fresh = real(UnitTypes.dagger, 140, 36);
        Unit close = real(UnitTypes.nova, 140, 30), far = real(UnitTypes.nova, 136, 30);
        hurt(patient);
        pin(patient, fresh, close, far);
        ticks(45);
        boolean went = medic(patient) == close;
        close.kill();
        ticks(30);
        rig.ok("лекарь погиб - раненый идёт к другому", went && medic(patient) == far, went);
        far.kill();
        ticks(30);
        pinned.clear();
        pins.clear();
        float from = patient.x;
        ticks(240);
        rig.ok("лекарей не осталось - идёт дальше сам", medic(patient) == null && !mending(patient)
            && from - patient.x > 60f, Mathf.round(from - patient.x));
    }

    private void backsOff(){
        begin(Tactic.rotation);
        Building duo = rig.turret(Blocks.duo, 100, 30, Items.copper);
        duo.maxHealth = duo.health = 1e9f;
        turrets = new Building[]{duo};
        Unit fresh = sturdy(UnitTypes.dagger, 114, 30), nova = sturdy(UnitTypes.nova, 117, 30);
        Unit patient = real(UnitTypes.dagger, 120, 30);
        //пока разведка замечает турель, все стоят на местах
        pin(fresh, nova, patient);
        wounded.add(patient);
        ticks(60);
        float inFire = nova.dst(duo);
        boolean went = medic(patient) == nova;
        pinned.clear();
        pins.clear();
        ticks(420);
        boolean safe = !brain.squads.dangerousAt(Team.crux, false, ThreatCost.toughness(nova.type.health), nova.x, nova.y);
        rig.ok("под огнём лекарь пятится вместе с раненым", went && nova.dst(duo) > inFire + 16f && safe,
            went, Mathf.round(inFire), Mathf.round(nova.dst(duo)), "безопасно", safe);
        float stop = nova.dst(duo);
        ticks(120);
        rig.ok("а выйдя из-под огня, стоит и не бежит дальше", Math.abs(nova.dst(duo) - stop) < 16f
            && ahead(patient, nova) < 0f, Mathf.round(nova.dst(duo)));
    }

    private void survives(){
        boolean[] alive = new boolean[2];
        for(int round = 0; round < 2; round++){
            begin(round == 0 ? Tactic.retreat : Tactic.rotation);
            //стена с одним проходом, за ним пять турелей: обойти нельзя
            turrets = squads.chokeMap(false);
            core = squads.core();
            squads.unlock(round == 0 ? Tactic.retreat : Tactic.rotation);
            //раненый впереди всех: без смены турели достанутся ему первому
            Unit patient = real(UnitTypes.dagger, 72, 35), nova = sturdy(UnitTypes.nova, 76, 35);
            sturdy(UnitTypes.dagger, 76, 33);
            sturdy(UnitTypes.dagger, 76, 37);
            hurt(patient);
            ticks(900);
            alive[round] = !patient.dead && patient.isAdded();
        }
        rig.ok("раненый впереди без смены гибнет под огнём, а со сменой выживает", !alive[0] && alive[1],
            "без смены жив", alive[0], "со сменой жив", alive[1]);
    }
}
