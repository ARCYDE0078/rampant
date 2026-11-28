package rampant.ui;

import arc.*;
import mindustry.game.*;
import mindustry.gen.*;
import rampant.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Раздел «RAMPANT» в настройках игры. */
public final class SettingsUi{
    private SettingsUi(){}

    public static void build(){
        CampaignUi.build();
        ui.settings.addCategory("@rampant.category", Icon.units, table -> {
            table.checkPref(Brain.setEnabled, true);
            table.checkPref(Experience.setAllTactics, false);
            table.sliderPref(Experience.setMindCap, MindRules.unlimited, 0, MindRules.unlimited,
                i -> Core.bundle.get("rampant.mind." + i));
            table.checkPref(Director.setMoods, true);
            table.sliderPref(Experience.setDifficulty, Difficulty.normal.ordinal(), 0, Difficulty.values().length - 1,
                i -> Core.bundle.get("rampant.difficulty." + i));
            table.sliderPref(Experience.setAttempts, 0, 0, AttemptMode.values().length - 1,
                i -> Core.bundle.get("rampant.attempts." + AttemptMode.byIndex(i).name()));
            table.checkPref(Brain.setRecon, false);
            table.sliderPref(Overlay.setHeatmap, Overlay.off, 0, Overlay.modes - 1,
                i -> Core.bundle.get("rampant.heatmap." + i));
            table.checkPref(Hud.setHud, false);
            table.sliderPref(Experience.setDebugXp, -1, -1, 30,
                i -> i < 0 ? Core.bundle.get("rampant.debug.off") : String.valueOf(i * 100));
        });
    }
}
