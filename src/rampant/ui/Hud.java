package rampant.ui;

import arc.*;
import arc.scene.event.*;
import arc.util.*;
import mindustry.ui.*;
import rampant.*;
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

        if(brain.uses(Tactic.rally) || brain.uses(Tactic.support) || brain.uses(Tactic.callBreach)) appendSquads();

        text.append(Core.bundle.get("rampant.hud.perf"));
        for(Perf.Timer timer : brain.perf.all){
            text.append("\n  ").append(Core.bundle.get("rampant.hud.perf." + timer.name))
                .append(": ").append(fixed(timer.average)).append(" / ").append(fixed(timer.worst));
        }
    }

    private void appendSquads(){
        int gathering = 0, attacking = 0, escorting = 0;
        for(Squad squad : brain.squads.list()){
            if(squad.state() == Squad.State.gather) gathering++;
            else if(squad.state() == Squad.State.assault) attacking++;
            escorting += squad.escorting();
        }
        text.append(Core.bundle.format("rampant.hud.squads", brain.squads.list().size, gathering, attacking, escorting)).append('\n');

        int breaches = 0, calls = 0;
        for(Hotspots.Spot spot : brain.squads.hotspots.all()){
            if(!spot.active()) continue;
            if(spot.kind == Hotspots.Kind.breach) breaches++;
            else calls++;
        }
        text.append(Core.bundle.format("rampant.hud.spots", breaches, calls)).append('\n');
    }

    private static String fixed(float v){
        return Strings.fixed(v, 2);
    }
}
