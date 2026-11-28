package rampant;

import arc.*;
import arc.input.*;
import mindustry.game.EventType.*;
import mindustry.mod.*;
import rampant.ui.*;

import static mindustry.Vars.*;

public class RampantMod extends Mod{
    public final Brain brain = new Brain();
    private final Overlay overlay = new Overlay(brain);
    private final Hud hud = new Hud(brain);
    private KeyBind heatmapKey;

    public RampantMod(){
        Events.on(WorldLoadEvent.class, e -> brain.reset());
        Events.on(ResetEvent.class, e -> brain.reset());
        //игра уже увеличила счётчик попыток и применила правила сектора
        Events.on(SectorLaunchEvent.class, e -> {
            if(brain.enabled() && !net.client()) brain.experience.onSectorLaunch(e.sector);
        });
        Events.on(WaveEvent.class, e -> brain.onWave());
        Events.on(UnitDestroyEvent.class, e -> brain.onUnitDestroyed(e.unit));
        //событие приходит, пока постройка ещё на клетке
        Events.on(BlockDestroyEvent.class, e -> brain.onBlockDestroyed(e.tile.build));
        //приходит на каждое попадание пули по постройке; объект события общий, храним только его поля
        Events.on(BuildDamageEvent.class, e -> brain.onBuildDamaged(e.build, e.source));
        Events.run(Trigger.update, brain::update);
        //сразу после подсчёта врагов игрой и до таймера волн
        Events.run(Trigger.beforeGameUpdate, brain::countCargo);

        Events.on(ClientLoadEvent.class, e -> {
            SettingsUi.build();
            hud.build();
            Events.run(Trigger.draw, overlay::draw);
            Events.run(Trigger.update, this::pollKeys);
            //на паузе игра пересчитывает врагов каждый кадр, а beforeGameUpdate молчит - поправляем то,
            //что на экране. Следующий кадр пересчитает заново, так что дважды груз не прибавится
            Events.run(Trigger.preDraw, () -> {
                if(state.isGame() && state.isPaused()) brain.countCargo();
            });
        });
    }

    @Override
    public void init(){
        if(headless) return;
        //без клавиши по умолчанию, чтобы ни с чем не столкнуться; назначается в настройках управления.
        //Приведение к KeybindValue нужно: в форках бывают лишние перегрузки add(String, KeyCode, ...)
        heatmapKey = KeyBind.add("rampant-heatmap", (KeyBind.KeybindValue)KeyCode.unset, "rampant");
    }

    private void pollKeys(){
        if(heatmapKey == null || !state.isGame() || Core.scene.hasField() || Core.scene.hasDialog()) return;
        if(Core.input.keyTap(heatmapKey)) Overlay.cycle();
    }
}
