package rampant.squad;

import arc.util.*;
import mindustry.entities.abilities.*;
import mindustry.gen.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;

/**
 * Щитоносцы впереди: кто в отряде несёт щит на лбу, кому его пропускать и за чью спину ему встать,
 * когда щит сбит. Здесь только решается; водят юнитов их ИИ.
 */
public final class Vanguard{
    /** Что у юнита со щитом: щита на лбу нет, он цел или сбит и ещё не набрал заряд. */
    private enum Stance{none, up, down}

    private final Brain brain;

    Vanguard(Brain brain){
        this.brain = brain;
    }

    /** Дуговой щит на лбу этого юнита, или null. */
    public static @Nullable ShieldArcAbility shield(Unit unit){
        Ability[] abilities = unit.abilities;
        for(int i = 0; i < abilities.length; i++){
            if(abilities[i] instanceof ShieldArcAbility arc
                && VanguardRules.front(arc.max, arc.angle, arc.angleOffset)) return arc;
        }
        return null;
    }

    private static Stance stance(Member m){
        ShieldArcAbility arc = shield(m.unit);
        if(arc == null) return Stance.none;
        m.shieldDown = VanguardRules.down(m.shieldDown, arc.data, arc.max);
        return m.shieldDown ? Stance.down : Stance.up;
    }

    /** Щитоносец с целым щитом: ему место впереди. */
    boolean up(Member m){
        return brain.uses(Tactic.vanguard) && stance(m) == Stance.up;
    }

    /** Щитоносец со сбитым щитом: щитом для других он пока не служит. */
    boolean broken(Member m){
        return brain.uses(Tactic.vanguard) && stance(m) == Stance.down;
    }

    /** Участник отряда, идущего строем, или null: бегущим, идущим напролом и шумящей приманке не до строя. */
    private @Nullable Member formed(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit || !brain.uses(Tactic.vanguard) || squad.role == Squad.Role.decoy) return null;
        return squad.state == Squad.State.march || squad.state == Squad.State.gather
            || squad.state == Squad.State.assault ? m : null;
    }

    /** Свой, с которым строй считается: рядом и не занят отдельным делом. */
    private static boolean counts(Member other, Member m){
        return other != m && other.anchor() == null && other.medic == null && other.tease == null
            && other.present() && m.unit.within(other.unit, VanguardRules.reach);
    }

    private static int steps(RouteField field, int x, int y){
        if(x < 0 || y < 0 || x >= field.width || y >= field.height) return FieldSolver.unreachable;
        return field.stepsLeft(x + y * field.width);
    }

    /** Сбит ли щит у щитоносца, идущего в строю: тогда ему пора назад. */
    public boolean exposed(SquadMember owner, Unit unit){
        Member m = formed(owner, unit);
        return m != null && stance(m) == Stance.down;
    }

    /**
     * Ведёт ли щитоносец тех, кому придётся лезть под огонь: тогда расстреливать турели издалека он не
     * встаёт - остался бы позади своих.
     */
    public boolean leads(SquadMember owner, Unit unit){
        Member m = formed(owner, unit);
        if(m == null || stance(m) != Stance.up) return false;
        Squad squad = m.squad;
        for(int i = 0; i < squad.members.size; i++){
            Member other = squad.members.get(i);
            if(counts(other, m) && shield(other.unit) == null
                && !KiteRules.longRange(other.unit.type.maxRange)) return true;
        }
        return false;
    }

    /** Самый задний из своих по дороге field - за его спину и встают, или null: прятаться не за кого. */
    public @Nullable Unit cover(SquadMember owner, Unit unit, RouteField field){
        Member m = formed(owner, unit);
        if(m == null || stance(m) != Stance.down) return null;
        Squad squad = m.squad;
        Unit last = null;
        int most = -1;
        for(int i = 0; i < squad.members.size; i++){
            Member other = squad.members.get(i);
            if(!counts(other, m) || stance(other) == Stance.down) continue;
            int there = steps(field, other.unit.tileX(), other.unit.tileY());
            if(there == FieldSolver.unreachable || there <= most) continue;
            most = there;
            last = other.unit;
        }
        return last;
    }

    /**
     * С какой долей скорости идти по дороге, чтобы щитоносцы оказались впереди: остальные притормаживают,
     * пока ни один из целых щитов их не обогнал, а оторвавшийся щитоносец ждёт своих. Пока щит у кого-то
     * сбит, остальные не обгоняют его в скорости.
     */
    public float pace(SquadMember owner, Unit unit, RouteField field, int tileX, int tileY){
        Member m = formed(owner, unit);
        if(m == null) return 1f;
        Stance own = stance(m);
        //со сбитым щитом ведёт отдельный ход, а догоняя своих, он не медлит
        if(own == Stance.down) return 1f;
        int mine = steps(field, tileX, tileY);
        if(mine == FieldSolver.unreachable) return 1f;

        Squad squad = m.squad;
        int nearest = Integer.MAX_VALUE;
        float keeping = 1f;
        boolean waiting = false, covered = false;
        for(int i = 0; i < squad.members.size; i++){
            Member other = squad.members.get(i);
            if(!counts(other, m)) continue;
            Stance theirs = stance(other);
            if(own == Stance.none && theirs == Stance.down){
                keeping = Math.min(keeping, VanguardRules.matching(other.unit.type.speed, unit.type.speed));
            }
            if(own == Stance.up ? theirs != Stance.none : theirs != Stance.up) continue;
            int there = steps(field, other.unit.tileX(), other.unit.tileY());
            if(there == FieldSolver.unreachable) continue;
            if(own == Stance.up){
                nearest = Math.min(nearest, there);
            }else if(VanguardRules.ahead(there, mine)){
                covered = true;
            }else{
                waiting = true;
            }
        }
        if(own == Stance.up) waiting = nearest != Integer.MAX_VALUE && VanguardRules.tooFar(nearest, mine);
        return waiting && !covered ? VanguardRules.slowPace : keeping;
    }
}
