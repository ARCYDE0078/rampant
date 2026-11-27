package rampant.ai;

import mindustry.ai.types.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import rampant.*;
import rampant.logic.*;

/**
 * Подменяет юнитам ИИ-команд обычные контроллеры на свои - и только их: приказы игрока и ИИ-стратега,
 * процессорное управление и контроллеры других модов (в том числе наследников обычных) не трогаются.
 * Пока тактика не открыта, не меняется ничего.
 * <p>
 * В сохранение и по сети контроллер уходит как обычный ИИ: после загрузки игра ставит штатный,
 * и следующий обход заменяет его снова.
 */
public final class Takeover{
    private Takeover(){}

    public static void sweep(Brain brain){
        boolean ground = brain.uses(Tactic.groundAvoid), air = brain.uses(Tactic.airAvoid);
        if(!ground && !air) return;

        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            if(!Brain.isAiTeam(unit.team)) continue;

            UnitController controller = unit.controller();
            if(controller == null) continue;
            Class<?> type = controller.getClass();

            if(ground && type == GroundAI.class){
                unit.controller(new RampantGroundAI(brain));
            }else if(ground && type == SuicideAI.class){
                unit.controller(new RampantSuicideAI(brain));
            }else if(air && type == FlyingAI.class && unit.hasWeapons()){
                //безоружным (моно и им подобным) наш ИИ ничего не даёт - пусть остаются как были
                unit.controller(new RampantFlyingAI(brain));
            }
        }
    }
}
