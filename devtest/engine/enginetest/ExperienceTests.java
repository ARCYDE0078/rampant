package enginetest;

import arc.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.game.EventType.*;
import mindustry.io.*;
import mindustry.type.*;
import rampant.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Этап 1: опыт ИИ и скорость обучения. */
public class ExperienceTests{
    private final Rig rig;

    public ExperienceTests(Rig rig){
        this.rig = rig;
    }

    public void run(){
        custom();
        campaign();
    }

    private void custom(){
        Experience xp = rig.brain.experience;
        Core.settings.remove(Experience.setDifficulty);
        Core.settings.remove(Experience.setDebugXp);
        rig.map(100, 100);
        rig.step(5);

        rig.ok("новая партия: опыта нет", xp.stored() == 0f);
        logic.runWave();
        rig.ok("волна на нормальной вне кампании = +100", close(xp.stored(), 100f), xp.stored());

        Core.settings.put(Experience.setDifficulty, Difficulty.eradication.ordinal());
        logic.runWave();
        rig.ok("волна на истребляющей = +200", close(xp.stored(), 300f), xp.stored());
        Core.settings.put(Experience.setDifficulty, Difficulty.normal.ordinal());

        Experience.Speed speed = xp.speed();
        rig.ok("вне кампании сектор и попытки не влияют", speed.sector == 1f && speed.attempts == 1f && speed.players == 1f);

        Core.settings.put(Experience.setDebugXp, 7);
        rig.ok("отладочный ползунок подменяет опыт", close(xp.current(), 700f) && close(xp.stored(), 300f), xp.current());
        Core.settings.put(Experience.setDebugXp, -1);
        rig.ok("ползунок выключен - опыт настоящий", close(xp.current(), 300f));

        merciless(xp);

        Rules copy = JsonIO.read(Rules.class, JsonIO.write(state.rules));
        rig.ok("опыт переживает запись правил (сохранение)", "300.0".equals(copy.tags.get(Experience.tagXp)), copy.tags.get(Experience.tagXp));

        Core.settings.put(Brain.setEnabled, false);
        logic.runWave();
        rig.ok("выключенный мод опыт не копит", close(xp.stored(), 300f));
        Core.settings.put(Brain.setEnabled, true);

        state.rules.waves = false;
        state.rules.attackMode = true;
        rig.step((int)Experience.attackInterval - 60);
        rig.ok("атака без волн: раньше срока опыта нет", close(xp.stored(), 300f), xp.stored());
        rig.step(120);
        rig.ok("атака без волн: за две минуты +100", close(xp.stored(), 400f), xp.stored());
    }

    /** Настройка «враг сразу знает все тактики» и выключение мода. Опыта в этот момент 300. */
    private void merciless(Experience xp){
        rig.step(30);
        rig.ok("на 300 опыта сбор отрядов ещё закрыт",
            rig.brain.uses(Tactic.groundAvoid) && !rig.brain.uses(Tactic.rally) && !xp.unlocked(Tactic.rally));

        Core.settings.put(Experience.setAllTactics, true);
        rig.step(1);
        rig.ok("беспощадный режим: враг пользуется всем написанным", matchesReady(xp));
        Core.settings.put(Experience.setDebugXp, 0);
        rig.step(1);
        rig.ok("беспощадный режим сильнее отладочного ползунка", matchesReady(xp));
        Core.settings.remove(Experience.setDebugXp);
        rig.ok("беспощадный режим не меняет накопленный опыт", close(xp.stored(), 300f), xp.stored());

        rig.ok("разведка работает", rig.brain.intels.size > 0);
        Core.settings.put(Brain.setEnabled, false);
        rig.step(1);
        boolean none = true;
        for(Tactic tactic : Tactic.values()) none &= !rig.brain.uses(tactic);
        rig.ok("выключатель сильнее беспощадного режима", none);
        rig.ok("при выключении всё насчитанное отпущено", rig.brain.intels.isEmpty()
            && rig.brain.squads.list().isEmpty() && rig.brain.routes.slots().isEmpty());
        Core.settings.put(Brain.setEnabled, true);
        Core.settings.remove(Experience.setAllTactics);
        rig.step(30);
        rig.ok("включили обратно - разведка вернулась", rig.brain.intels.size > 0);
        rig.ok("без беспощадного режима враг вернулся к заслуженному",
            rig.brain.uses(Tactic.groundAvoid) && !rig.brain.uses(Tactic.rally));
    }

    private boolean matchesReady(Experience xp){
        for(Tactic tactic : Tactic.values()){
            if(rig.brain.uses(tactic) != tactic.ready || xp.unlocked(tactic) != tactic.ready) return false;
        }
        return true;
    }

    private void campaign(){
        Experience xp = rig.brain.experience;
        logic.reset();
        state.rules = new Rules();
        rig.brain.reset();

        Sector sector = Planets.serpulo.sectors.get(15);
        String key = Experience.memoryKey(sector);
        Difficulty oldDifficulty = sector.planet.campaignRules.difficulty;
        state.rules.sector = sector;

        sector.planet.campaignRules.difficulty = Difficulty.hard;
        sector.info.attempts = 3;
        Core.settings.put(key, 800f);
        Events.fire(new SectorLaunchEvent(sector));
        int tier = Learning.sectorTier(sector.threat);
        if(sector.preset != null && sector.preset.difficulty >= SectorDifficulty.unreasonable) tier = 4;
        rig.ok("тяжёлая, 3-я попытка: враг помнит четверть опыта", close(xp.stored(), 200f), xp.stored());
        rig.ok("номер попытки и сложность сектора зафиксированы", xp.attemptNumber() == 3 && xp.sectorTier() == tier, xp.attemptNumber(), xp.sectorTier(), "угроза", sector.threat);

        Experience.Speed speed = xp.speed();
        float total = Math.min(3f, 1.5f * Learning.sectorMultiplier(tier) * 1.2f);
        rig.ok("множитель кампании складывается из частей",
            close(speed.difficulty, 1.5f) && close(speed.attempts, 1.2f) && close(speed.total, total), speed.total);
        xp.add(100f);
        rig.ok("прирост учитывает множитель", close(xp.stored(), 200f + 100f * total), xp.stored());
        rig.ok("память сектора не уменьшается", close(Core.settings.getFloat(key, 0f), 800f));
        xp.add(1000f);
        rig.ok("память сектора растёт вместе с опытом", close(Core.settings.getFloat(key, 0f), xp.stored()), Core.settings.getFloat(key, 0f));

        //угроза сектора в игре меняется после захвата соседей - уже начатую партию это не трогает
        float oldThreat = sector.threat;
        sector.threat = oldThreat > 0.5f ? 0f : 1f;
        rig.ok("сложность сектора не меняется посреди партии", xp.sectorTier() == tier);
        sector.threat = oldThreat;

        sector.info.attempts = 1;
        Events.fire(new SectorLaunchEvent(sector));
        rig.ok("первая попытка: старая память стёрта", xp.stored() == 0f && !Core.settings.has(key));

        sector.planet.campaignRules.difficulty = Difficulty.easy;
        sector.info.attempts = 4;
        Core.settings.put(key, 800f);
        Events.fire(new SectorLaunchEvent(sector));
        rig.ok("лёгкая, 4-я попытка: памяти нет, скорость x0.8", xp.stored() == 0f && close(xp.speed().attempts, 0.8f), xp.speed().attempts);

        Core.settings.put(Experience.setAttempts, AttemptMode.remember.ordinal());
        Events.fire(new SectorLaunchEvent(sector));
        rig.ok("настройка «враг помнит» работает и на лёгкой", close(xp.stored(), 200f) && close(xp.speed().attempts, 1.3f), xp.stored(), xp.speed().attempts);

        Core.settings.put(Experience.setAttempts, AttemptMode.ignore.ordinal());
        Events.fire(new SectorLaunchEvent(sector));
        rig.ok("настройка «не влияет»", xp.stored() == 0f && xp.speed().attempts == 1f);

        //старое сохранение без наших меток
        state.rules.tags.clear();
        sector.info.attempts = 2;
        rig.ok("сохранение без меток: значения берутся из сектора", xp.attemptNumber() == 2 && xp.sectorTier() == tier && xp.stored() == 0f);

        Core.settings.remove(Experience.setAttempts);
        Core.settings.remove(key);
        sector.planet.campaignRules.difficulty = oldDifficulty;
        sector.info.attempts = 0;
        state.rules = new Rules();
    }

    private static boolean close(float a, float b){
        return Math.abs(a - b) < 0.01f;
    }
}
