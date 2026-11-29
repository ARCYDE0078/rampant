package rampant.ai;

import arc.math.*;
import arc.math.geom.*;
import arc.util.*;
import mindustry.core.*;
import mindustry.gen.*;
import mindustry.world.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/**
 * Уход из-под артиллерии. Отходит только тот, кто успевает выйти из взрыва: от чего не уйти, ради
 * того и отвлекаться незачем. Урон наносит только само падение, поэтому важно одно - где юнит окажется
 * в этот миг. Из безопасных вариантов (включая «переждать») берётся тот, что дальше продвигает по пути:
 * артиллерия бьёт на опережение, и шаг строго «от взрыва» гнал бы отряд назад.
 * <p>
 * Двух вещей уклонение не делает. У глубокой воды юнит не отворачивает и не пережидает: свои же
 * столкнули бы его туда. И под непрерывным обстрелом не топчется вечно: потеряв слишком много пути,
 * идёт напролом, пока не наверстает.
 */
final class Dodge{
    private static final int directions = 16;
    /** Снаряды, падающие почти одновременно, учитываются вместе. */
    private static final float together = 20f;
    private static final Vec2 move = new Vec2();

    /** Ход юнита, пока было спокойно, в долях его скорости: по нему видно, куда он придёт, если не мешать. */
    private final Vec2 course = new Vec2();
    /** Сколько пути потеряно на уклонения, см. {@link DodgeRules#spend}. */
    private float spent;
    private boolean fed;

    /**
     * @param hops от снарядов, не достающих летящих, юнит спасается подскоком
     * @return true - в этот ход юнит уходит из-под снаряда или пережидает его
     */
    boolean step(Brain brain, Unit unit, boolean hops){
        return step(brain, unit, hops, null);
    }

    /** @param plan куда юнит собрался в этот ход (в долях скорости), если не тем же ходом, что раньше; или null */
    boolean step(Brain brain, Unit unit, boolean hops, @Nullable Vec2 plan){
        float speed = unit.speed();
        if(!(speed > 0.01f)) return false;
        if(plan != null) course.set(plan);
        Shells.Shell shell = !fed && brain.uses(Tactic.dodge) && !unit.isFlying()
            ? threat(brain.shells, unit, speed, hops) : null;
        if(shell == null || besideDeep(unit)){
            if(plan == null) course.set(unit.vel).scl(1f / speed).limit(1f);
            calm();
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
            if(!open(brain.mines, unit, unit.x + dx * probe, unit.y + dy * probe)) continue;
            best = score;
            bestAngle = angle;
            found = true;
            stay = false;
        }
        if(!found){
            calm();
            return false;
        }

        float forward = 0f;
        if(!stay){
            move.trns(bestAngle, speed);
            unit.movePref(move);
            forward = move.dot(course) / speed;
        }
        spent = DodgeRules.spend(spent, Time.delta, forward);
        if(spent >= DodgeRules.patience) fed = true;
        return true;
    }

    private void calm(){
        spent = DodgeRules.rest(spent, Time.delta);
        if(spent <= 0f) fed = false;
    }

    /** Есть ли совсем рядом глубина, в которой этот юнит утонет. */
    private static boolean besideDeep(Unit unit){
        if(!unit.canDrown() || unit.type.hovering) return false;
        int radius = 1 + Mathf.ceil(unit.hitSize / 2f / tilesize);
        int cx = unit.tileX(), cy = unit.tileY();
        for(int dx = -radius; dx <= radius; dx++){
            for(int dy = -radius; dy <= radius; dy++){
                Tile tile = world.tile(cx + dx, cy + dy);
                if(tile != null && tile.floor().isLiquid && tile.floor().drownTime > 0f && !tile.solid()) return true;
            }
        }
        return false;
    }

    /** Штраф за точку, куда в то же время падает ещё чей-то снаряд. */
    private static float crossfire(Shells shells, Unit unit, Shells.Shell threat, float x, float y, float radius){
        float penalty = 0f;
        for(int i = 0; i < shells.size(); i++){
            Shells.Shell other = shells.get(i);
            if(other == threat || other.fresh || other.team == unit.team.id
                || Math.abs(other.lands - threat.lands) > together) continue;
            if(DodgeRules.hits(x - other.x, y - other.y, DodgeRules.danger(other.radius, unit.hitSize))){
                penalty += radius * 2f;
            }
        }
        return penalty;
    }

    private static boolean open(Mines mines, Unit unit, float x, float y){
        int tx = World.toTile(x), ty = World.toTile(y);
        return (tx == unit.tileX() && ty == unit.tileY())
            || (DirectPath.passable(mines, unit, tx, ty) && DirectPath.clear(mines, unit, x, y));
    }

    /**
     * Самый скорый из чужих снарядов, под который юнит попадёт и от которого может спастись:
     * либо он уже в зоне и успевает выйти, либо придёт туда своим ходом как раз к падению.
     */
    private @Nullable Shells.Shell threat(Shells shells, Unit unit, float speed, boolean hops){
        Shells.Shell worst = null;
        for(int i = 0; i < shells.size(); i++){
            Shells.Shell shell = shells.get(i);
            if(shell.team == unit.team.id || shell.fresh || (hops && shell.groundOnly)) continue;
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
