package rampant.ai;

import arc.struct.*;
import arc.util.*;
import mindustry.game.*;
import mindustry.gen.*;
import rampant.*;
import rampant.intel.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Один прицельный десант: куда везти и что там ломать. Объект общий для всех носителей, летящих к
 * одному скоплению, и для всех, кого они высадили, - поэтому общие у них и поля маршрутов.
 */
public final class Airdrop{
    private static final RaidIntel.Kind[] allKinds = RaidIntel.Kind.values();

    final Team team;
    /** Метка маршрутов. Идёт вниз от нуля, а у налётов - вверх, так что они не пересекаются. */
    final int tag;
    /** Клетки крупной сетки: середина скопления и откуда вылетал первый носитель. */
    final int cell, from;
    final float x, y;
    /** Цели: позиции построек, а рядом - какой там был блок и почему он в целях. Из них же строятся дороги. */
    private final IntSeq targets = new IntSeq(), blocks = new IntSeq(), kinds = new IntSeq();
    /** Когда в последний раз проверяли цели. */
    private double checked = -1.0;
    /** Когда в последний раз по этому десанту кто-то спрашивал дорогу. */
    double used;

    Airdrop(Team team, int tag, int cell, int from, float x, float y){
        this.team = team;
        this.tag = tag;
        this.cell = cell;
        this.from = from;
        this.x = x;
        this.y = y;
    }

    /** Только для чтения. Это тот самый список, по которому строятся дороги. */
    public IntSeq targets(){
        return targets;
    }

    void add(RaidIntel.Mark mark){
        targets.add(mark.pos);
        blocks.add(mark.block);
        kinds.add(mark.kind.ordinal());
    }

    /** Убирает разрушенное, не чаще раза за тик. @return осталось ли что ломать */
    boolean alive(Brain brain){
        if(state.tick != checked){
            Intel intel = brain.intel(team);
            if(intel != null){
                checked = state.tick;
                for(int i = targets.size - 1; i >= 0; i--){
                    if(intel.raids.stands(targets.get(i), blocks.get(i), allKinds[kinds.get(i)])) continue;
                    targets.removeIndex(i);
                    blocks.removeIndex(i);
                    kinds.removeIndex(i);
                }
            }
        }
        return !targets.isEmpty();
    }

    /** Ближайшая цель, до края которой от юнита не дальше reach; прежняя, пока достаётся, не меняется. */
    @Nullable Building target(Unit unit, float reach, @Nullable Building current){
        return Raids.nearest(targets, blocks, unit, reach, current);
    }
}
