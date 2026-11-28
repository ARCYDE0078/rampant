package rampant.intel;

import arc.func.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.*;
import rampant.path.*;

import java.util.*;

import static mindustry.Vars.*;

/**
 * Шоковые мины, на которых враг уже подорвался: вместе с соседними по минному полю он их помнит
 * и обходит. Про остальные мины он не знает ничего.
 */
public class Mines{
    /** Даже самый быстрый наземный юнит за это время клетку не проскочит. */
    private static final float lookTicks = 4f;
    /** Сработавшая мина выдаёт и соседей в этом радиусе (в клетках). */
    public static final int fieldRadius = 2;
    /** Пропавшую мину забывают не сразу: игрок обычно ставит новую на то же место. */
    public static final float forgetTicks = 3600f;
    private static final int[] nothing = {};

    /** По командам: клетка (номер в карте) -> когда на ней в последний раз стояла мина. */
    private final IntMap<IntFloatMap> known = new IntMap<>();
    private final IntSeq keys = new IntSeq();
    private final Cons<Unit> look = this::look;
    private float timer;

    public void clear(){
        known.clear();
        timer = 0f;
    }

    public void update(float delta){
        timer -= delta;
        if(timer > 0f) return;
        timer = lookTicks;
        prune();
        Groups.unit.each(look);
    }

    /** Знает ли команда о мине в этой клетке. */
    public boolean knows(Team team, int index){
        IntFloatMap seen = known.get(team.id);
        return seen != null && seen.containsKey(index);
    }

    /** Все разведанные командой клетки с минами, по порядку номеров. */
    public int[] spots(Team team){
        IntFloatMap seen = known.get(team.id);
        if(seen == null || seen.size == 0) return nothing;
        int[] result = seen.keys().toArray().toArray();
        Arrays.sort(result);
        return result;
    }

    /** Действуют ли мины на тех, кто ходит дорогами этого вида. Пауки парят над ними, корабли туда не заходят. */
    public static boolean matters(int costType){
        return costType != mindustry.ai.Pathfinder.costLegs && costType != mindustry.ai.Pathfinder.costNaval;
    }

    private void look(Unit unit){
        //те же условия, при которых игра сама задевает юнитом то, на чём он стоит
        if(!(unit.controller() instanceof Routes.Routed) || !unit.isGrounded() || unit.type.hovering) return;
        Tile tile = unit.tileOn();
        if(tile == null || !hostile(tile.build, unit.team) || !tile.build.enabled || knows(unit.team, tile.array())) return;
        discover(unit.team, tile);
    }

    private static boolean hostile(@Nullable Building build, Team team){
        return build instanceof ShockMine.ShockMineBuild && build.team != team;
    }

    private void discover(Team team, Tile center){
        IntFloatMap seen = known.get(team.id);
        if(seen == null) known.put(team.id, seen = new IntFloatMap());
        for(int dx = -fieldRadius; dx <= fieldRadius; dx++){
            for(int dy = -fieldRadius; dy <= fieldRadius; dy++){
                Tile tile = world.tile(center.x + dx, center.y + dy);
                if(tile != null && hostile(tile.build, team)) seen.put(tile.array(), Time.time);
            }
        }
    }

    private void prune(){
        for(IntMap.Entry<IntFloatMap> entry : known){
            Team team = Team.get(entry.key);
            IntFloatMap seen = entry.value;
            keys.clear();
            seen.keys().toArray(keys);
            for(int i = 0; i < keys.size; i++){
                int index = keys.get(i);
                //пока мина на месте, отсчёт забывания начинается заново
                if(hostile(world.tiles.geti(index).build, team)) seen.put(index, Time.time);
                else if(Time.time - seen.get(index, 0f) > forgetTicks) seen.remove(index, 0f);
            }
        }
    }
}
