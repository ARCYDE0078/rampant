package rampant.ui;

import arc.*;
import arc.scene.event.*;
import arc.util.*;
import mindustry.ui.*;
import mindustry.gen.*;
import rampant.*;
import rampant.ai.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.squad.*;
import rampant.util.*;

import static mindustry.Vars.*;

/** Отладочная панель слева: опыт, множитель, разведка и время расчётов. */
public class Hud{
    public static final String setHud = "rampant-hud";

    private final Brain brain;
    private final StringBuilder text = new StringBuilder();
    private float nextRefresh;

    public Hud(Brain brain){
        this.brain = brain;
    }

    public void build(){
        ui.hudGroup.fill(table -> {
            table.name = "rampant-hud";
            table.left();
            table.table(Styles.black6, inner -> inner.label(this::text).left().pad(6f)).left();
            table.touchable = Touchable.disabled;
            table.visibility = () -> Core.settings.getBool(setHud, false) && ui.hudfrag.shown && brain.active();
        });
    }

    private CharSequence text(){
        //строки пересобираем несколько раз в секунду, а не каждый кадр
        if(Time.globalTime >= nextRefresh || Time.globalTime < nextRefresh - 60f){
            nextRefresh = Time.globalTime + 15f;
            refresh();
        }
        return text;
    }

    private void refresh(){
        text.setLength(0);
        Experience xp = brain.experience;
        Experience.Speed speed = xp.speed();

        text.append("[accent]RAMPANT[]\n");
        text.append(Core.bundle.format("rampant.hud.xp", (int)xp.current(), (int)xp.stored())).append('\n');
        int level = xp.allTactics() ? MindRules.unlimited : MindRules.levelOf(xp.current());
        text.append(Core.bundle.format("rampant.hud.level", Core.bundle.get("rampant.hud.level." + level))).append('\n');
        text.append(Core.bundle.format("rampant.hud.speed", fixed(speed.total), fixed(speed.difficulty),
            fixed(speed.sector), fixed(speed.players), fixed(speed.attempts))).append('\n');

        int ready = 0, unlocked = 0;
        Tactic next = null;
        for(Tactic tactic : Tactic.values()){
            if(!tactic.ready) continue;
            ready++;
            if(xp.unlocked(tactic)){
                unlocked++;
            }else if(next == null || tactic.threshold < next.threshold){
                next = tactic;
            }
        }
        if(ready == 0){
            text.append(Core.bundle.get("rampant.hud.notactics")).append('\n');
        }else{
            text.append(Core.bundle.format("rampant.hud.tactics", unlocked, ready));
            if(next != null) text.append(Core.bundle.format("rampant.hud.next", next.threshold));
            text.append('\n');
        }

        for(Intel intel : brain.intels){
            text.append(Core.bundle.format("rampant.hud.turrets", intel.team.coloredName(),
                intel.turrets.size, intel.seenCount())).append('\n');
        }

        if(brain.director.running()) appendDirector();

        if(brain.uses(Tactic.rally) || brain.uses(Tactic.support) || brain.uses(Tactic.callBreach)
            || brain.uses(Tactic.retreat) || brain.uses(Tactic.kiting) || brain.uses(Tactic.novaFlight)
            || brain.uses(Tactic.sabotage) || brain.uses(Tactic.guard)) appendSquads();
        if(brain.uses(Tactic.transport)) appendCarriers();

        text.append(Core.bundle.get("rampant.hud.perf"));
        for(Perf.Timer timer : brain.perf.all){
            text.append("\n  ").append(Core.bundle.get("rampant.hud.perf." + timer.name))
                .append(": ").append(fixed(timer.average)).append(" / ").append(fixed(timer.worst));
        }
    }

    /** Настроение, а под ним - сколько у кого очков и почём сейчас хитрости. */
    private void appendDirector(){
        Director director = brain.director;
        text.append(Core.bundle.format("rampant.hud.mood",
            Core.bundle.get("rampant.moodname." + director.mood().name()), director.book().wavesLeft)).append('\n');
        if(director.free()){
            text.append(Core.bundle.get("rampant.hud.free")).append('\n');
            return;
        }
        for(Intel intel : brain.intels){
            text.append(Core.bundle.format("rampant.hud.points", intel.team.coloredName(),
                Strings.fixed(director.book().points(intel.team.id), 1), price(director, Maneuver.pincers),
                price(director, Maneuver.raid), price(director, Maneuver.drop))).append('\n');
        }
    }

    /** Цена хитрости; в настроении без хитростей её нет. */
    private static String price(Director director, Maneuver maneuver){
        return director.mood().maneuvers ? Strings.fixed(director.price(maneuver), 1) : "-";
    }

    private void appendSquads(){
        int gathering = 0, attacking = 0, retreating = 0, charging = 0, escorting = 0, kiting = 0, flying = 0, waiting = 0;
        int mending = 0, bearers = 0, stripped = 0, cutting = 0, middle = 0;
        for(Squad squad : brain.squads.list()){
            if(squad.state() == Squad.State.gather) gathering++;
            else if(squad.state() == Squad.State.assault) attacking++;
            else if(squad.state() == Squad.State.retreat) retreating++;
            else if(squad.state() == Squad.State.charge) charging++;
            escorting += squad.escorting();
            for(Member member : squad.members()){
                Unit unit = member.unit();
                if(member.medic() != null) mending++;
                if(Vanguard.shield(unit) != null){
                    bearers++;
                    if(member.shieldDown()) stripped++;
                }
                if(unit.controller() instanceof RampantGroundAI ai){
                    if(brain.squads.midline.holds(ai, unit)) middle++;
                    if(ai.kiting()) kiting++;
                    if(ai.wantsAir() || ai.flying()) flying++;
                    if(ai.baiting()) waiting++;
                    if(ai.cutting()) cutting++;
                }
            }
        }
        text.append(Core.bundle.format("rampant.hud.squads", brain.squads.list().size, gathering, attacking)).append('\n');
        text.append(Core.bundle.format("rampant.hud.retreats", retreating, charging)).append('\n');
        text.append(Core.bundle.format("rampant.hud.roles", escorting, kiting, flying)).append('\n');

        int breaches = 0, calls = 0;
        for(Hotspots.Spot spot : brain.squads.hotspots.all()){
            if(!spot.active()) continue;
            if(spot.kind == Hotspots.Kind.breach) breaches++;
            else calls++;
        }
        text.append(Core.bundle.format("rampant.hud.spots", breaches, calls)).append('\n');
        if(brain.uses(Tactic.guard)) appendGuards();
        if(brain.uses(Tactic.pincers)) appendPincers();
        if(brain.uses(Tactic.sabotage)) appendRaids();
        if(brain.uses(Tactic.rotation)) text.append(Core.bundle.format("rampant.hud.rotation", mending)).append('\n');
        if(brain.uses(Tactic.vanguard)){
            text.append(Core.bundle.format("rampant.hud.vanguard", bearers, stripped)).append('\n');
        }
        if(brain.uses(Tactic.midline)) text.append(Core.bundle.format("rampant.hud.midline", middle)).append('\n');
        if(brain.uses(Tactic.perimeter)){
            text.append(Core.bundle.format("rampant.hud.perimeter", brain.squads.perimeter.besieging(),
                brain.squads.perimeter.escorting())).append('\n');
        }
        if(brain.uses(Tactic.cutSupply)) text.append(Core.bundle.format("rampant.hud.cutting", cutting)).append('\n');
        if(brain.uses(Tactic.tease)){
            text.append(Core.bundle.format("rampant.hud.teases", brain.squads.teases.count())).append('\n');
        }
        if(brain.uses(Tactic.hunt)){
            int hunters = 0;
            for(Hunts.Hunt hunt : brain.squads.hunts.list()) hunters += hunt.hunters().size;
            text.append(Core.bundle.format("rampant.hud.hunts", brain.squads.hunts.list().size, hunters)).append('\n');
        }
        if(brain.uses(Tactic.bait)){
            text.append(Core.bundle.format("rampant.hud.baits", waiting, brain.squads.baits.posts())).append('\n');
        }
    }

    private void appendGuards(){
        int alarms = 0, defenders = 0;
        for(Guards.Alarm alarm : brain.squads.guards.list()){
            if(!alarm.active()) continue;
            alarms++;
            for(Squad squad : alarm.squads()) defenders += squad.size();
        }
        text.append(Core.bundle.format("rampant.hud.guard", alarms, defenders)).append('\n');
    }

    private void appendRaids(){
        int raids = 0, raiders = 0, targets = 0, marks = 0;
        for(Raids.Plan plan : brain.squads.raids.plans()){
            if(!plan.active()) continue;
            raids++;
            raiders += plan.squad().size();
            targets += plan.targets().size;
        }
        for(Intel intel : brain.intels) marks += intel.raids.marks.size;
        text.append(Core.bundle.format("rampant.hud.raids", raids, raiders, targets, marks)).append('\n');
    }

    private void appendPincers(){
        int flanking = 0, decoys = 0;
        for(Pincers.Plan plan : brain.squads.pincers.plans()){
            if(!plan.active()) continue;
            flanking += plan.flank().size();
            if(plan.decoy() != null) decoys += plan.decoy().size();
        }
        text.append(Core.bundle.format("rampant.hud.pincers", flanking, decoys)).append('\n');
    }

    /** Перевозчики на время рейса выходят из отрядов, поэтому считаем их по всем юнитам. */
    private void appendCarriers(){
        int loaded = 0, aboard = 0, fetching = 0;
        for(Unit unit : Groups.unit){
            if(!(unit.controller() instanceof Carrier carrier) || !Brain.isAiTeam(unit.team)) continue;
            int passengers = TransportSteering.passengers(unit);
            if(passengers > 0) loaded++;
            aboard += passengers;
            if(carrier.transport().pick() != null) fetching++;
        }
        text.append(Core.bundle.format("rampant.hud.carriers", loaded, aboard, fetching)).append('\n');
    }

    private static String fixed(float v){
        return Strings.fixed(v, 2);
    }
}
