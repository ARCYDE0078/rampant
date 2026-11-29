package rampant.squad;

import mindustry.gen.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.util.*;

/**
 * Середина строя: кому в отряде идти за чужими спинами и кого ради этого ждать. Здесь только решается,
 * с какой скоростью идти по дороге; водят юнитов их ИИ.
 */
public final class Midline{
    private final Brain brain;

    Midline(Brain brain){
        this.brain = brain;
    }

    /** Из тех ли юнит, кому место в середине: см. {@link MidlineRules#member}. */
    public static boolean member(Unit unit){
        return MidlineRules.member(unit.isFlying() || unit.type.flying, Arms.pointDefense(unit.type),
            Arms.groundRange(unit.type));
    }

    /** Участник отряда, идущего строем, или null: бегущим, идущим напролом и шумящей приманке не до строя. */
    private Member formed(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit || !brain.uses(Tactic.midline) || squad.flying()
            || squad.role == Squad.Role.decoy) return null;
        return squad.state == Squad.State.march || squad.state == Squad.State.gather
            || squad.state == Squad.State.assault ? m : null;
    }

    /** Свой, с которым строй считается: рядом и не занят отдельным делом. */
    private static boolean counts(Member other, Member m){
        return other != m && other.anchor() == null && other.medic == null && other.tease == null
            && other.present() && !other.owner.aside() && !other.unit.isFlying()
            && m.unit.within(other.unit, MidlineRules.reach);
    }

    private static int steps(RouteField field, int x, int y){
        if(x < 0 || y < 0 || x >= field.width || y >= field.height) return FieldSolver.unreachable;
        return field.stepsLeft(x + y * field.width);
    }

    /** Идёт ли юнит сейчас за спинами своих: передних вокруг хватает, чтобы за ними держаться. */
    public boolean holds(SquadMember owner, Unit unit){
        Member m = formed(owner, unit);
        if(m == null || !member(unit)) return false;
        Squad squad = m.squad;
        float front = 0f;
        for(int i = 0; i < squad.members.size; i++){
            Member other = squad.members.get(i);
            if(counts(other, m) && !member(other.unit) && !brain.squads.vanguard.broken(other)){
                front += other.unit.maxHealth;
            }
        }
        return MidlineRules.guarded(front, unit.maxHealth);
    }

    /**
     * С какой долей скорости идти по дороге. Свой в середине притормаживает, пока впереди меньше половины
     * передних. Передний у самого огня, пока сам не под ним, ждёт того, кто сбивает снаряды, если тот отстал.
     *
     * @param safeHere там, где юнит сейчас, огонь не достаёт
     * @param fireAhead чуть дальше по его дороге уже стреляют
     */
    public float pace(SquadMember owner, Unit unit, RouteField field, int tileX, int tileY, boolean safeHere,
                      boolean fireAhead){
        Member m = formed(owner, unit);
        if(m == null) return 1f;
        boolean middle = member(unit);
        //ждать прикрытия есть смысл только на подходе: под огнём медлить нельзя, а на пустой дороге незачем
        if(!middle && !(safeHere && fireAhead)) return 1f;
        int mine = steps(field, tileX, tileY);
        if(mine == FieldSolver.unreachable) return 1f;

        Squad squad = m.squad;
        int front = 0, ahead = 0;
        float frontHealth = 0f;
        boolean lagging = false;
        for(int i = 0; i < squad.members.size; i++){
            Member other = squad.members.get(i);
            if(!counts(other, m)) continue;
            Unit mate = other.unit;
            if(middle){
                if(member(mate) || brain.squads.vanguard.broken(other)) continue;
            }else if(Arms.pointDefense(mate.type) <= 0f){
                continue;
            }
            int there = steps(field, mate.tileX(), mate.tileY());
            if(there == FieldSolver.unreachable) continue;
            if(middle){
                front++;
                frontHealth += mate.maxHealth;
                if(MidlineRules.ahead(there, mine)) ahead++;
            }else if(MidlineRules.covers(there, mine, Arms.pointDefense(mate.type))){
                return 1f;
            }else{
                lagging = true;
            }
        }
        if(!middle) return lagging ? MidlineRules.slowPace : 1f;
        return MidlineRules.guarded(frontHealth, unit.maxHealth) && !MidlineRules.placed(ahead, front)
            ? MidlineRules.slowPace : 1f;
    }
}
