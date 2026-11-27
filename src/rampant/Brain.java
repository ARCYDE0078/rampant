package rampant;

import arc.*;
import arc.struct.*;
import arc.util.*;
import mindustry.game.*;
import mindustry.game.Teams.*;
import mindustry.gen.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.util.*;

import static mindustry.Vars.*;

/** Общий цикл мода. Работает только там, где считается игра: одиночная партия или хост. */
public class Brain{
    public static final String setEnabled = "rampant-enabled";
    public static final String setRecon = "rampant-recon";

    /**
     * Раз в столько тиков выполняется одна фаза обновления. Фазы разнесены по разным кадрам,
     * чтобы расчёты не складывались в один заметный рывок.
     */
    public static final float phaseTicks = 20f;
    private static final int phasesPerCycle = 3;

    public final Experience experience = new Experience();
    public final Perf perf = new Perf();
    /** Разведка по командам ИИ; обычно здесь одна команда волн. */
    public final Seq<Intel> intels = new Seq<>();

    private final Seq<Team> teams = new Seq<>();
    private float timer;
    private int phase, cycle;

    public boolean enabled(){
        return Core.settings.getBool(setEnabled, true);
    }

    /** Считает ли мод что-нибудь прямо сейчас. */
    public boolean active(){
        return enabled() && !net.client() && state.isGame() && !state.isEditor();
    }

    public static boolean isAiTeam(Team team){
        return team != Team.derelict && team.isAI() && !team.rules().rtsAi;
    }

    /** Вызывается при загрузке любой карты. */
    public void reset(){
        intels.clear();
        experience.reset();
        perf.reset();
        timer = 0f;
        phase = 0;
        cycle = 0;
    }

    public @Nullable Intel intel(Team team){
        for(int i = 0; i < intels.size; i++){
            if(intels.get(i).team == team) return intels.get(i);
        }
        return null;
    }

    /** Раз в кадр. */
    public void update(){
        if(!active() || state.isPaused() || state.gameOver) return;

        experience.tick(Time.delta);

        timer += Time.delta;
        if(timer < phaseTicks) return;
        //после долгого лага не пытаемся «догнать» пропущенные фазы
        timer = Math.min(timer - phaseTicks, phaseTicks);

        runPhase();
    }

    private void runPhase(){
        syncTeams();

        long start = Time.nanos();
        if(phase == 0){
            boolean recon = Core.settings.getBool(setRecon, false);
            for(int i = 0; i < intels.size; i++){
                intels.get(i).fadeDeaths(phaseTicks * phasesPerCycle);
                intels.get(i).updateThreat(recon);
            }
            perf.threat.add(Time.timeSinceNanos(start));
        }else if(phase == 1){
            for(int i = 0; i < intels.size; i++) intels.get(i).updateMobile();
            perf.mobile.add(Time.timeSinceNanos(start));
        }else if(cycle % 3 == 0){
            //постройки меняются медленно, а обходить их дороже всего - обновляем втрое реже
            for(int i = 0; i < intels.size; i++) intels.get(i).updateValue();
            perf.value.add(Time.timeSinceNanos(start));
        }

        phase++;
        if(phase >= phasesPerCycle){
            phase = 0;
            cycle++;
        }
    }

    /** Заводит разведку для новых команд ИИ и убирает для пропавших. */
    private void syncTeams(){
        teams.clear();
        if(state.rules.waves && isAiTeam(state.rules.waveTeam)) teams.add(state.rules.waveTeam);
        Seq<TeamData> present = state.teams.present;
        for(int i = 0; i < present.size; i++){
            Team team = present.get(i).team;
            if(isAiTeam(team) && !teams.contains(team)) teams.add(team);
        }

        for(int i = intels.size - 1; i >= 0; i--){
            Intel intel = intels.get(i);
            boolean sameWorld = intel.grid.tilesWide == world.width() && intel.grid.tilesHigh == world.height();
            if(!sameWorld || !teams.contains(intel.team)) intels.remove(i);
        }

        for(int i = 0; i < teams.size; i++){
            Team team = teams.get(i);
            if(intel(team) != null) continue;
            Intel intel = new Intel(team, world.width(), world.height());
            //сразу заполняем все слои, чтобы новая команда не жила секунду «вслепую»
            intel.updateThreat(Core.settings.getBool(setRecon, false));
            intel.updateMobile();
            intel.updateValue();
            intels.add(intel);
        }
    }

    public void onUnitDestroyed(Unit unit){
        if(!active()) return;
        Intel intel = intel(unit.team);
        if(intel != null) intel.unitLost(unit);
    }

    public void onWave(){
        if(active()) experience.onWave();
    }
}
