package rampant.ai;

import arc.math.*;
import arc.math.geom.*;
import arc.util.*;
import mindustry.core.*;
import mindustry.gen.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;

/**
 * Уход из-под артиллерии. Отходит только тот, кто успевает выйти из взрыва: от чего не уйти, ради
 * того и отвлекаться незачем. Урон наносит только само падение, поэтому важно одно - где юнит окажется
 * в этот миг. Из безопасных вариантов (включая «переждать») берётся тот, что дальше продвигает по пути:
 * артиллерия бьёт на опережение, и шаг строго «от взрыва» гнал бы отряд назад.
 */
final class Dodge{
    private static final int directions = 16;
    /** Снаряды, падающие почти одновременно, учитываются вместе. */
    private static final float together = 20f;
    private static final Vec2 move = new Vec2();

    /** Ход юнита, пока было спокойно, в долях его скорости: по нему видно, куда он придёт, если не мешать. */
    private final Vec2 course = new Vec2();

    /** @return true - в этот ход юнит уходит из-под снаряда или пережидает его */
    boolean step(Brain brain, Unit unit){
        float speed = unit.speed();
        if(!(speed > 0.01f)) return false;
        Shells.Shell shell = brain.uses(Tactic.dodge) && !unit.isFlying() ? threat(brain.shells, unit, speed) : null;
        if(shell == null){
            course.set(unit.vel).scl(1f / speed).limit(1f);
            return false;
        }

        float radius = DodgeRules.danger(shell.radius, unit.hitSize);
        float reach = DodgeRules.reach(speed, shell.lands - Time.time);
        float px = unit.x - shell.x, py = unit.y - shell.y;
        float best = -Float.MAX_VALUE, bestAngle = 0f;
        boolean found = false, stay = false;
        if(!DodgeRules.hits(px, py, radius)){
            best = DodgeRules.score(0f, 0f) - crossfire(brain.shells, unit, shell, unit.x, unit.y, radius);
            found = stay = true;
        }
        for(int i = 0; i < directions; i++){
            float angle = i * 360f / directions;
            float dx = Mathf.cosDeg(angle), dy = Mathf.sinDeg(angle);
            if(DodgeRules.hits(px + dx * reach, py + dy * reach, radius)) continue;
            float exit = DodgeRules.exit(px, py, dx, dy, radius);
            float score = DodgeRules.score((dx * course.x + dy * course.y) * reach, exit)
                - crossfire(brain.shells, unit, shell, unit.x + dx * reach, unit.y + dy * reach, radius);
            if(score <= best) continue;
            //щуп чуть дальше нужного: впритык к стене или воде юнит до края не дойдёт
            float probe = Math.max(exit, Math.min(reach, radius)) + unit.hitSize / 2f;
            if(!open(unit, unit.x + dx * probe, unit.y + dy * probe)) continue;
            best = score;
            bestAngle = angle;
            found = true;
            stay = false;
        }
        if(!found) return false;

        if(!stay){
            move.trns(bestAngle, speed);
            unit.movePref(move);
        }
        return true;
    }

    /** Штраф за точку, куда в то же время падает ещё чей-то снаряд. */
    private static float crossfire(Shells shells, Unit unit, Shells.Shell threat, float x, float y, float radius){
        float penalty = 0f;
        for(int i = 0; i < shells.size(); i++){
            Shells.Shell other = shells.get(i);
            if(other == threat || other.team == unit.team.id || Math.abs(other.lands - threat.lands) > together) continue;
            if(DodgeRules.hits(x - other.x, y - other.y, DodgeRules.danger(other.radius, unit.hitSize))){
                penalty += radius * 2f;
            }
        }
        return penalty;
    }

    private static boolean open(Unit unit, float x, float y){
        int tx = World.toTile(x), ty = World.toTile(y);
        return (tx == unit.tileX() && ty == unit.tileY())
            || (DirectPath.passable(unit, tx, ty) && DirectPath.clear(unit, x, y));
    }

    /**
     * Самый скорый из чужих снарядов, под который юнит попадёт и от которого может спастись:
     * либо он уже в зоне и успевает выйти, либо придёт туда своим ходом как раз к падению.
     */
    private @Nullable Shells.Shell threat(Shells shells, Unit unit, float speed){
        Shells.Shell worst = null;
        for(int i = 0; i < shells.size(); i++){
            Shells.Shell shell = shells.get(i);
            if(shell.team == unit.team.id) continue;
            float left = shell.lands - Time.time;
            if(!(left > 0f) || (worst != null && shell.lands >= worst.lands)) continue;
            float danger = DodgeRules.danger(shell.radius, unit.hitSize);
            float px = unit.x - shell.x, py = unit.y - shell.y;
            if(DodgeRules.hits(px, py, danger)){
                if(danger - Mathf.len(px, py) > DodgeRules.reach(speed, left)) continue;
            }else if(!DodgeRules.hits(px + course.x * speed * left, py + course.y * speed * left, danger)){
                continue;
            }
            worst = shell;
        }
        return worst;
    }
}
