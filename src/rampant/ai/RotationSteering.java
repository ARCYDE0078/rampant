package rampant.ai;

import arc.math.geom.*;
import mindustry.core.*;
import mindustry.gen.*;
import rampant.squad.*;

/** Смена передовой в движении: раненый уходит за спину лекаря, а лекарь его дожидается. */
final class RotationSteering{
    /** Какую часть радиуса помощи держать между ними и с какой части уже можно стоять. */
    private static final float reachShare = 0.7f, settled = 0.9f;
    private static final float followGap = 16f, standRadius = 10f, slowRadius = 24f;
    /** На сколько вперёд лекарь намечает, куда пятиться. */
    private static final float backStep = 32f;
    private static final Vec2 heading = new Vec2(), move = new Vec2();

    /** Пытался ли на последнем ходу куда-то идти: добравшийся до места стоит, и это не застревание. */
    boolean walking;

    /** Раненый встаёт за спиной лекаря. @return false - дороги к нему нет, пусть действует обычный ИИ */
    boolean fallBack(RampantGroundAI ai, Unit unit, Unit medic){
        walking = false;
        float reach = Rotation.reach(medic.type);
        float gap = Math.min(reach * reachShare, medic.hitSize / 2f + unit.hitSize / 2f + followGap);
        SupportSteering.heading(medic, heading);
        float behind = (medic.x - unit.x) * heading.x + (medic.y - unit.y) * heading.y;
        //уже за спиной и помощь достаёт - топтаться в поисках точного места незачем
        if(behind >= gap / 2f && unit.within(medic, reach * settled)){
            ai.faceTarget();
            return true;
        }

        float x = medic.x - heading.x * gap, y = medic.y - heading.y * gap;
        if(!DirectPath.passable(ai.mines(), unit, World.toTile(x), World.toTile(y))
            || !DirectPath.clear(ai.mines(), unit, x, y)){
            //за спиной стена или вода - подходим к самому лекарю
            x = medic.x;
            y = medic.y;
            if(!DirectPath.clear(ai.mines(), unit, x, y)) return false;
        }
        go(ai, unit, x, y);
        ai.faceTarget();
        return true;
    }

    /**
     * Лекарь стоит и ждёт. Под огнём пятится, но только пока раненый у него за спиной: тот отступает
     * перед ним, и вместе они выходят из-под огня.
     */
    void attend(RampantGroundAI ai, Unit unit, Unit patient, boolean underFire){
        walking = false;
        if(underFire){
            SupportSteering.heading(unit, heading);
            boolean behind = (patient.x - unit.x) * heading.x + (patient.y - unit.y) * heading.y < 0f;
            float x = unit.x - heading.x * backStep, y = unit.y - heading.y * backStep;
            if(behind && DirectPath.clear(ai.mines(), unit, x, y)) go(ai, unit, x, y);
        }
        ai.faceTarget();
    }

    private void go(RampantGroundAI ai, Unit unit, float x, float y){
        float distance = unit.dst(x, y);
        if(distance <= standRadius) return;
        walking = true;
        move.set(x - unit.x, y - unit.y).setLength(ai.prefSpeed() * Math.min(1f, distance / slowRadius));
        unit.movePref(move);
    }
}
