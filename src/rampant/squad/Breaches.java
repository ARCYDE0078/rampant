package rampant.squad;

import arc.struct.*;
import arc.util.*;
import mindustry.core.*;
import mindustry.game.*;
import mindustry.gen.*;
import rampant.path.*;

import static mindustry.Vars.*;

/**
 * Общие проломы. Сама игра велит каждому бить ближайшую к нему стену, и урон размазывается по всей
 * линии. Здесь стоящие рядом сходятся на одной постройке, мешающей им пройти; когда она падает,
 * следующая берётся дальше по дороге - брешь растёт вглубь, а не вширь.
 */
public class Breaches{
    /** Чужая цель не дальше этого от своей помехи считается тем же проломом. */
    public static final float joinRadius = 96f;
    /** Цель, о которой столько тиков никто не вспоминал, забывается. */
    private static final float forgetTicks = 180f;
    /** Насколько клеток вперёд по дороге искать помеху сверх дальности стрельбы и предел поиска. */
    private static final int lookSlack = 4, maxLook = 40;
    /** Помеха не дальше стольких шагов по дороге - юнит уже упёрся в стену. */
    private static final int atWall = 3;
    private static final int maxFocuses = 64;

    private static final class Focus{
        int team, pos;
        float used;
    }

    /** Что решено для одного юнита. */
    public static class Choice{
        /** Общая цель или null. */
        public Building target;
        /** Юнит вплотную к стене: дальше по своей дороге не пройдёт. */
        public boolean atWall;
    }

    /** В порядке появления: из подходящих побеждает самая старая, и соседние очаги сливаются. */
    private final Seq<Focus> list = new Seq<>();

    public void reset(){
        list.clear();
    }

    /** Выбирает юниту постройку для пролома. */
    public void pick(Unit unit, @Nullable RouteField field, float reach, Choice out){
        out.target = null;
        out.atWall = false;
        if(field == null) return;

        int steps = Math.min(maxLook, (int)(reach / tilesize) + lookSlack);
        int x = unit.tileX(), y = unit.tileY(), step = 0;
        Building own = null;
        while(step < steps && own == null){
            if(x < 0 || y < 0 || x >= field.width || y >= field.height) return;
            int next = field.next(x, y);
            if(next < 0 || next == x + y * field.width) return;
            x = next % field.width;
            y = next / field.width;
            step++;
            Building build = world.build(x, y);
            if(build != null && blocks(unit, build, x, y)) own = build;
        }
        if(own == null) return;
        out.atWall = step <= atWall;

        float now = Time.time;
        Focus mine = null;
        for(int i = 0; i < list.size; i++){
            Focus focus = list.get(i);
            Building build = world.build(focus.pos);
            //упавшая, отбитая или забытая цель выбывает (время назад - значит, часы начались заново)
            if(build == null || build.pos() != focus.pos || !build.isValid() || now - focus.used > forgetTicks
                || now < focus.used){
                list.remove(i--);
                continue;
            }
            if(focus.team != unit.team.id || !enemy(unit.team, build)) continue;
            if(build != own && !joins(unit, own, build, reach)) continue;
            mine = focus;
            out.target = build;
            break;
        }

        if(mine == null){
            //новую заводит только тот, кто уже сам до неё достаёт
            if(!inReach(unit, own, reach)) return;
            if(list.size >= maxFocuses) list.remove(0);
            mine = new Focus();
            mine.team = unit.team.id;
            mine.pos = own.pos();
            list.add(mine);
            out.target = own;
        }
        mine.used = now;
    }

    private static boolean joins(Unit unit, Building own, Building other, float reach){
        if(!other.within(own, joinRadius) || !unit.within(other, reach + joinRadius)) return false;
        //либо её видно отсюда, либо это та же сплошная стена, вдоль которой можно дойти
        return clear(unit, other) || sameWall(unit.team, own, other);
    }

    /** Достаёт ли юнит до постройки. */
    public static boolean inReach(Unit unit, Building build, float reach){
        return unit.within(build, reach + build.block.size * tilesize / 2f);
    }

    /** Не заслоняет ли постройку другая: снаряд погас бы в той, что ближе. */
    public static boolean clear(Unit unit, Building target){
        return !World.raycast(unit.tileX(), unit.tileY(), target.tileX(), target.tileY(), (x, y) -> {
            if(world.tile(x, y) == null) return true;
            Building build = world.build(x, y);
            return build != target && world.tile(x, y).solid() && (build == null || build.team != unit.team);
        });
    }

    private static boolean sameWall(Team team, Building from, Building to){
        return !World.raycast(from.tileX(), from.tileY(), to.tileX(), to.tileY(), (x, y) -> {
            Building build = world.build(x, y);
            return build == null || !enemy(team, build);
        });
    }

    private static boolean enemy(Team team, Building build){
        return build.team != team && build.team != Team.derelict;
    }

    private static boolean blocks(Unit unit, Building build, int x, int y){
        return enemy(unit.team, build) && world.tile(x, y).solid() && !unit.canPass(x, y);
    }
}
