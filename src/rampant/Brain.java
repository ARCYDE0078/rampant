package rampant;

import arc.*;
import arc.struct.*;
import arc.util.*;
import mindustry.game.*;
import mindustry.game.Teams.*;
import mindustry.gen.*;
import mindustry.world.blocks.payloads.*;
import rampant.ai.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;
import rampant.util.*;

import java.util.*;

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
    /** Как часто искать юнитов, которым ещё не заменён ИИ. */
    private static final float takeoverTicks = 30f;
    private static final Tactic[] tactics = Tactic.values();

    public final Experience experience = new Experience();
    /** Настроения и очки: решает, когда врагу хитрить. */
    public final Director director = new Director(experience);
    public final Perf perf = new Perf();
    public final Routes routes = new Routes(perf);
    public final Squads squads = new Squads(this);
    public final Volleys volleys = new Volleys();
    /** Шоковые мины, о которых враг уже знает. */
    public final Mines mines = new Mines();
    /** Летящие снаряды артиллерии, от которых можно уйти. */
    public final Shells shells = new Shells();
    /** Заряжающиеся турели, от выстрела которых можно подскочить. */
    public final Charges charges = new Charges();
    /** Какие постройки сейчас проламывают сообща. */
    public final Breaches breaches = new Breaches();
    /** Хватает ли энергии обороне, с которой воюет враг. */
    public final PowerWatch power = new PowerWatch();
    /** Кто сколько огня готов дать по каждому силовому щиту. */
    public final ShieldPool shields = new ShieldPool();
    /** Прицельные десанты: куда носители везут пассажиров за оборону. */
    public final Airdrops airdrops = new Airdrops(this);
    /** Разведка по командам ИИ; обычно здесь одна команда волн. */
    public final Seq<Intel> intels = new Seq<>();

    private final Seq<Team> teams = new Seq<>();
    /** Что открыто на этом тике. ИИ спрашивает это на каждом шаге каждого юнита - считаем один раз. */
    private final boolean[] unlocked = new boolean[tactics.length];
    private float timer, takeoverTimer;
    private int phase, cycle;
    /** Был ли мод включён на прошлом кадре: выключение - повод один раз всё отпустить. */
    private boolean wasEnabled = true;

    public Brain(){
        //вокруг своих проломов враг боится огня меньше, и общая дорога сворачивает туда
        routes.setPenaltyHook((team, penalty, width, height) -> {
            if(uses(Tactic.callBreach)) squads.hotspots.relieve(team.id, penalty, width, height);
        });
    }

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

    /** Забыть всё насчитанное о поле боя: отряды, дороги, разведку. Опыт остаётся. */
    private void release(){
        teams.clear();
        intels.clear();
        routes.reset();
        squads.reset();
        airdrops.reset();
        volleys.reset();
        shields.clear();
        breaches.reset();
        shells.clear();
        charges.clear();
        mines.clear();
        power.clear();
        timer = takeoverTimer = 0f;
        phase = 0;
        cycle = 0;
    }

    /** Вызывается при загрузке любой карты. */
    public void reset(){
        release();
        experience.reset();
        director.reset();
        perf.reset();
        Arrays.fill(unlocked, false);
    }

    public @Nullable Intel intel(Team team){
        for(int i = 0; i < intels.size; i++){
            if(intels.get(i).team == team) return intels.get(i);
        }
        return null;
    }

    /** Только для стенда: эти тактики считаются закрытыми, чтобы замерять остальные по отдельности. */
    public final ObjectSet<Tactic> muted = new ObjectSet<>();

    /** Пользуется ли ИИ этой тактикой прямо сейчас: мод работает и опыта хватает. */
    public boolean uses(Tactic tactic){
        return unlocked[tactic.ordinal()];
    }

    private void refreshUnlocked(){
        boolean on = active();
        float xp = on ? experience.current() : 0f;
        boolean all = on && experience.allTactics();
        for(int i = 0; i < tactics.length; i++){
            unlocked[i] = on && tactics[i].unlockedAt(xp, all) && !muted.contains(tactics[i]);
        }
        routes.memory = uses(Tactic.memory);
        director.refresh(on, uses(Tactic.rally));
    }

    /** Раз в кадр, до обновления юнитов. */
    public void update(){
        //выше проверки паузы и выключения: выключенный мод обязан сразу вернуть юнитам обычное поведение
        refreshUnlocked();
        boolean enabled = enabled();
        if(wasEnabled && !enabled) release();
        wasEnabled = enabled;
        if(!active() || state.isPaused()) return;
        //и после конца игры: юниты ещё живут и подают заявки на залп
        volleys.update(Time.delta);
        if(state.gameOver) return;

        experience.tick(Time.delta);
        director.tick(Time.delta, teams);

        takeoverTimer -= Time.delta;
        if(takeoverTimer <= 0f){
            takeoverTimer = takeoverTicks;
            Takeover.sweep(this);
        }
        //раньше отрядов: им по этим сведениям решать, бить ли
        if(uses(Tactic.powerStrike)) power.update(Time.delta, teams);
        else power.clear();
        //раньше маршрутов: от проломов зависят штрафы на дорогах
        squads.update(Time.delta);
        //раньше дорог: только что найденная мина должна попасть уже в этот расчёт
        if(uses(Tactic.mines)) mines.update(Time.delta);
        else mines.clear();
        routes.mines = mines;
        routes.update(Time.delta, intels);
        //снаряды нужны и тем, кто уклоняется, и тем, кто подскакивает
        if(uses(Tactic.dodge) || uses(Tactic.novaFlight)) shells.update(Time.delta);
        else shells.clear();
        if(uses(Tactic.novaFlight)) charges.update(Time.delta, intels);
        else charges.clear();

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
                intels.get(i).updateThreat(recon, phaseTicks * phasesPerCycle);
                if(uses(Tactic.sabotage)) intels.get(i).raids.forgetEmpty(recon);
            }
            perf.threat.add(Time.timeSinceNanos(start));
        }else if(phase == 1){
            for(int i = 0; i < intels.size; i++) intels.get(i).updateMobile();
            perf.mobile.add(Time.timeSinceNanos(start));
        }else if(cycle % 3 == 0){
            //постройки меняются медленно, а обходить их дороже всего - обновляем втрое реже
            boolean recon = Core.settings.getBool(setRecon, false);
            for(int i = 0; i < intels.size; i++){
                intels.get(i).updateValue();
                if(surveysTargets()) intels.get(i).raids.update(recon);
            }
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
            boolean recon = Core.settings.getBool(setRecon, false);
            intel.updateThreat(recon);
            intel.updateMobile();
            intel.updateValue();
            if(surveysTargets()) intel.raids.update(recon);
            intels.add(intel);
        }
    }

    /** Нужен ли кому-нибудь список целей за обороной: он нужен и налётам, и прицельному десанту. */
    private boolean surveysTargets(){
        return uses(Tactic.sabotage) || uses(Tactic.airdrop);
    }

    /**
     * Взятых на борт игра не видит среди юнитов и не считала бы врагами: волна «кончалась» бы, пока они
     * летят. Возвращаем их в счётчик - сразу после того как игра его посчитала. Работает и при
     * выключенном моде, пока кто-то ещё на борту.
     */
    public void countCargo(){
        if(net.client() || !state.rules.waves) return;
        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            if(unit.team != state.rules.waveTeam || !(unit.controller() instanceof Carrier)
                || !(unit instanceof Payloadc pay)) continue;
            Seq<Payload> payloads = pay.payloads();
            for(int p = 0; p < payloads.size; p++){
                if(payloads.get(p) instanceof UnitPayload load && load.unit.isEnemy()) state.enemies++;
            }
        }
    }

    public void onUnitDestroyed(Unit unit){
        if(!active()) return;
        squads.unitLost(unit);
        if(unit.controller() instanceof Carrier carrier) carrier.transport().destroyed(unit);
        Intel intel = intel(unit.team);
        if(intel != null) intel.unitLost(unit);
    }

    public void onBlockDestroyed(Building build){
        if(active() && build != null) squads.buildingLost(build);
    }

    /** Пуля попала по постройке. Бывает много раз за кадр: сперва отсеиваем попадания по своим же. */
    public void onBuildDamaged(Building build, Bullet source){
        if(build != null && source != null && source.team != build.team && active()){
            squads.buildingDamaged(build, source);
        }
    }

    public void onWave(){
        if(!active()) return;
        experience.onWave();
        //эта же волна могла открыть тактику - директор должен узнать о ней до своего дохода
        refreshUnlocked();
        director.onWave(teams, uses(Tactic.sabotage) || uses(Tactic.transport));
    }
}
