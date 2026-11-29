package rampant.ai;

import arc.math.*;
import arc.struct.*;
import arc.util.*;
import mindustry.game.*;
import mindustry.gen.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;

import static mindustry.Vars.*;

/** Прицельные десанты: находит носителю цель за обороной, заказывает дороги и помнит неудачные места. */
public final class Airdrops{
    /** Десант, дорогу по которому столько никто не спрашивал, забывается. */
    private static final float forgetTicks = 600f;

    private final Brain brain;
    private final Seq<Airdrop> list = new Seq<>();
    /** Клетки, десант к которым недавно не вышел: команда -> клетка -> с какого момента снова можно. */
    private final IntMap<IntFloatMap> rejected = new IntMap<>();
    /** Только убывает, и при смене карты тоже: новый десант не должен подхватить поле старого. */
    private int nextTag;

    public Airdrops(Brain brain){
        this.brain = brain;
    }

    /** Десанты, о которых ещё помнят, - для тестов. */
    public Seq<Airdrop> list(){
        return list;
    }

    public void reset(){
        list.clear();
        rejected.clear();
    }

    /** Десант летит и идёт по тихим дорогам, поэтому без обхода турелей он не имеет смысла. */
    boolean usable(){
        return brain.uses(Tactic.airdrop) && brain.uses(Tactic.airAvoid) && brain.uses(Tactic.groundAvoid);
    }

    /** Куда этому носителю везти пассажиров за оборону, или null, если достойного места нет. */
    @Nullable Airdrop plan(Unit carrier){
        Intel intel = brain.intel(carrier.team);
        if(!usable() || intel == null || intel.raids.marks.isEmpty()) return null;
        float now = (float)state.tick;
        IntFloatMap skip = rejectedBy(carrier.team);
        RaidIntel.Cluster cluster = intel.raids.bestStock(ThreatCost.toughness(carrier.type.health),
            carrier.x, carrier.y, skip, now);
        if(cluster == null) return null;
        Building core = carrier.closestEnemyCore();
        if(core != null && !RaidRules.worthFlying(carrier.dst(core), carrier.dst(cluster.x, cluster.y))){
            //для носителя в другом конце карты это же место может оказаться по пути - отвергаем ненадолго
            intel.raids.shun(skip, cluster.cell, now + RaidRules.retryTicks);
            return null;
        }

        //к этому скоплению уже летают - берём тот же десант, чтобы не считать вторые такие же дороги.
        //Сравниваем середины, а не клетки: носители с разных сторон выбирают у одного места разные клетки
        for(int i = list.size - 1; i >= 0; i--){
            Airdrop other = list.get(i);
            if(state.tick - other.used > forgetTicks || !other.alive(brain)){
                list.remove(i);
            }else if(other.team == carrier.team
                && Mathf.within(other.x, other.y, cluster.x, cluster.y, RaidRules.targetRadius)){
                return other;
            }
        }

        Airdrop drop = new Airdrop(carrier.team, --nextTag, cluster.cell,
            intel.grid.index(carrier.x, carrier.y), cluster.x, cluster.y);
        Seq<RaidIntel.Mark> marks = intel.raids.stockTargets(cluster);
        for(int i = 0; i < marks.size; i++) drop.add(marks.get(i));
        if(!drop.alive(brain)){
            intel.raids.shun(skip, cluster.cell, now + RaidRules.retryTicks);
            return null;
        }
        drop.used = state.tick;
        list.add(drop);
        return drop;
    }

    /** До этого скопления не долететь: на время оставляем его в покое. */
    void reject(Airdrop drop){
        Intel intel = brain.intel(drop.team);
        if(intel != null){
            intel.raids.shun(rejectedBy(drop.team), drop.cell, (float)state.tick + RaidRules.rejectTicks);
        }
    }

    /** Дорога носителя к целям десанта. */
    Routes.Slot airSlot(Airdrop drop, int toughness){
        drop.used = state.tick;
        return brain.routes.raid(drop.team, true, 0, toughness, false, drop.tag, drop.targets(), drop.from);
    }

    /** Наземная дорога к целям десанта - для высаженных. */
    Routes.Slot groundSlot(Airdrop drop, int costType, int toughness, boolean breaker){
        drop.used = state.tick;
        return brain.routes.raid(drop.team, false, costType, toughness, breaker, drop.tag, drop.targets(), -1);
    }

    private IntFloatMap rejectedBy(Team team){
        IntFloatMap map = rejected.get(team.id);
        if(map == null) rejected.put(team.id, map = new IntFloatMap());
        return map;
    }
}
