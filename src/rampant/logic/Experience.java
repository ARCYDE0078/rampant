package rampant.logic;

import arc.*;
import arc.util.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;

import static mindustry.Vars.*;

/**
 * «Опыт ИИ»: копится по ходу партии и открывает тактики.
 * Хранится в state.rules.tags - попадает в сохранение вместе с картой. Между попытками на секторе
 * память лежит в настройках игры.
 */
public class Experience{
    public static final String tagXp = "rampant-xp";
    public static final String tagSectorTier = "rampant-sector-tier";
    public static final String tagAttempts = "rampant-attempts";

    /** Настройки мода. */
    public static final String setDebugXp = "rampant-debug-xp";
    public static final String setDifficulty = "rampant-difficulty";
    public static final String setAttempts = "rampant-attempts-mode";
    /** Хардкор: враг с первой волны знает все тактики. */
    public static final String setAllTactics = "rampant-all-tactics";
    /** Потолок ума: насколько умным враг вообще может стать, см. {@link MindRules}. */
    public static final String setMindCap = "rampant-mind-cap";

    public static final float perWave = 100f;
    /** В режиме атаки без волн столько тиков заменяют одну волну. */
    public static final float attackInterval = 120f * 60f;

    private float attackTimer;

    /** Разбор множителя - для отладочной панели. */
    public static class Speed{
        public float difficulty = 1f, sector = 1f, players = 1f, attempts = 1f, total = 1f;
    }

    private final Speed speed = new Speed();

    public void reset(){
        attackTimer = 0f;
    }

    /** Накопленный в этой партии опыт. */
    public float stored(){
        return Strings.parseFloat(state.rules.tags.get(tagXp, "0"), 0f);
    }

    /** Опыт, по которому открываются тактики: отладочный ползунок перекрывает настоящий. */
    public float current(){
        return shown(stored());
    }

    /**
     * Какая часть накопленного идёт в дело. Потолок ума сам опыт не трогает: он копится дальше, и
     * поднятый потолок сразу возвращает врагу всё, до чего он дорос. Отладочный ползунок потолка не знает.
     */
    private float shown(float stored){
        int debug = Core.settings.getInt(setDebugXp, -1);
        return debug >= 0 ? debug * 100f : Math.min(stored, MindRules.cap(mindCap()));
    }

    public int mindCap(){
        return Core.settings.getInt(setMindCap, MindRules.unlimited);
    }

    /**
     * Хардкор не трогает сам опыт: он копится и запоминается как обычно, поэтому после выключения
     * настройки враг оказывается ровно там, до чего дорос.
     */
    public boolean allTactics(){
        return Core.settings.getBool(setAllTactics, false);
    }

    public boolean unlocked(Tactic tactic){
        return tactic.unlockedAt(current(), allTactics());
    }

    public int difficultyOrdinal(){
        Sector sector = state.rules.sector;
        if(state.isCampaign() && sector != null) return sector.planet.campaignRules.difficulty.ordinal();
        //вне кампании сложности нет - берём из настройки мода
        return Core.settings.getInt(setDifficulty, Difficulty.normal.ordinal());
    }

    public AttemptMode attemptMode(){
        return Learning.resolve(AttemptMode.byIndex(Core.settings.getInt(setAttempts, 0)), difficultyOrdinal());
    }

    private static int tierOf(Sector sector){
        boolean unreasonable = sector.preset != null && sector.preset.difficulty >= SectorDifficulty.unreasonable;
        return unreasonable ? 4 : Learning.sectorTier(sector.threat);
    }

    /** Уровень сложности сектора фиксируется один раз: после захвата соседей игра пересчитывает угрозу. */
    public int sectorTier(){
        Sector sector = state.rules.sector;
        if(!state.isCampaign() || sector == null) return -1;
        int tier = Strings.parseInt(state.rules.tags.get(tagSectorTier, "-1"), -1);
        if(tier < 0){
            tier = tierOf(sector);
            state.rules.tags.put(tagSectorTier, String.valueOf(tier));
        }
        return tier;
    }

    public int attemptNumber(){
        Sector sector = state.rules.sector;
        if(!state.isCampaign() || sector == null) return 1;
        int n = Strings.parseInt(state.rules.tags.get(tagAttempts, "-1"), -1);
        if(n < 0){
            n = Math.max(1, sector.info.attempts);
            state.rules.tags.put(tagAttempts, String.valueOf(n));
        }
        return n;
    }

    public Speed speed(){
        int tier = sectorTier();
        speed.difficulty = Learning.campaignDifficulty(difficultyOrdinal());
        speed.sector = tier < 0 ? 1f : Learning.sectorMultiplier(tier);
        speed.players = Learning.players(Groups.player.size());
        speed.attempts = state.isCampaign() ? Learning.attempts(attemptMode(), attemptNumber()) : 1f;
        speed.total = Learning.total(speed.difficulty, speed.sector, speed.players, speed.attempts);
        return speed;
    }

    /** @param base опыт до множителя */
    public void add(float base){
        float before = stored();
        float after = before + base * speed().total;
        float shownBefore = current();
        state.rules.tags.put(tagXp, String.valueOf(after));
        remember(after);
        float shownAfter = current();

        boolean all = allTactics();
        for(Tactic tactic : Tactic.values()){
            //в хардкоре всё уже открыто - «враг научился» было бы неправдой
            if(!all && tactic.crossed(shownBefore, shownAfter)){
                announce("rampant.unlock." + tactic.name());
            }
        }
    }

    public void onWave(){
        add(perWave);
    }

    /** Раз в кадр: в атаке без волн опыт идёт по времени. */
    public void tick(float delta){
        if(state.rules.waves || !state.rules.attackMode) return;
        attackTimer += delta;
        if(attackTimer >= attackInterval){
            attackTimer -= attackInterval;
            add(perWave);
        }
    }

    public static String memoryKey(Sector sector){
        return "rampant-mem-" + sector.planet.name + "-" + sector.id;
    }

    private void remember(float xp){
        Sector sector = state.rules.sector;
        if(!state.isCampaign() || sector == null) return;
        String key = memoryKey(sector);
        if(xp > Core.settings.getFloat(key, 0f)) Core.settings.put(key, xp);
    }

    /** Новая высадка на сектор. Игра уже увеличила sector.info.attempts и запустила партию. */
    public void onSectorLaunch(Sector sector){
        reset();
        int attempts = Math.max(1, sector.info.attempts);
        String key = memoryKey(sector);
        //первая попытка - либо новый сектор, либо кампанию сбросили: старую память выбрасываем
        if(attempts <= 1) Core.settings.remove(key);

        float start = Learning.carriedXp(attemptMode(), attempts, Core.settings.getFloat(key, 0f));
        state.rules.tags.put(tagXp, String.valueOf(start));
        state.rules.tags.put(tagSectorTier, String.valueOf(tierOf(sector)));
        state.rules.tags.put(tagAttempts, String.valueOf(attempts));

        if(start > 0f) announce("rampant.remembers");
    }

    /** Подсказка игроку - себе и всем клиентам. Ею же пользуется директор. */
    static void announce(String key){
        String text = Core.bundle.get(key);
        Log.info("[RAMPANT] @", Strings.stripColors(text));
        if(!headless && ui != null) ui.showInfoToast(text, 6f);
        //на хосте Call.infoToast только рассылает клиентам, локально его показали строкой выше
        if(net.server()) Call.infoToast(text, 6f);
    }
}
