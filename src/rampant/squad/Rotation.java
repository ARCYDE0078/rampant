package rampant.squad;

import arc.struct.*;
import arc.util.*;
import mindustry.entities.abilities.*;
import mindustry.gen.*;
import mindustry.type.*;
import rampant.*;
import rampant.logic.*;

/**
 * Смена передовой: тяжело раненый отходит за спину лекаря, лекарь его дожидается, а здоровые идут
 * дальше и принимают огонь на себя. Тут решается только кто к кому идёт; водят юнитов их ИИ.
 */
public final class Rotation{
    private final Brain brain;
    private final Seq<Member> medics = new Seq<>();

    Rotation(Brain brain){
        this.brain = brain;
    }

    /**
     * Сколько здоровья в секунду юнит этого типа возвращает соседу с таким запасом. Читается из типа
     * каждый раз: патчи карты могут менять способности.
     */
    public static float healing(UnitType medic, float maxHealth){
        float sum = 0f;
        for(int i = 0; i < medic.abilities.size; i++){
            Ability ability = medic.abilities.get(i);
            if(ability instanceof RepairFieldAbility repair){
                sum += (repair.amount + repair.healPercent / 100f * maxHealth) * 60f / Math.max(repair.reload, 1f);
            }else if(ability instanceof EnergyFieldAbility energy && energy.hitUnits){
                sum += energy.healPercent / 100f * maxHealth * 60f / Math.max(energy.reload, 1f);
            }
        }
        return sum;
    }

    /** До какого щита юнит этого типа доводит соседей. */
    public static float shielding(UnitType medic){
        float max = 0f;
        for(int i = 0; i < medic.abilities.size; i++){
            if(medic.abilities.get(i) instanceof ShieldRegenFieldAbility shield) max = Math.max(max, shield.max);
        }
        return max;
    }

    /** Докуда достаёт его лечение или щит. 0 - не лекарь. */
    public static float reach(UnitType medic){
        float reach = 0f;
        for(int i = 0; i < medic.abilities.size; i++){
            Ability ability = medic.abilities.get(i);
            if(ability instanceof RepairFieldAbility repair) reach = Math.max(reach, repair.range);
            else if(ability instanceof ShieldRegenFieldAbility shield) reach = Math.max(reach, shield.range);
            else if(ability instanceof EnergyFieldAbility energy && energy.hitUnits && energy.healPercent > 0f){
                reach = Math.max(reach, energy.range);
            }
        }
        return reach;
    }

    private static boolean healer(UnitType type){
        return reach(type) > 0f;
    }

    /** Раз в обход отрядов, до раздачи опекаемых саппортам. */
    void update(Squads squads, Seq<Squad> list, float now){
        boolean on = brain.uses(Tactic.rotation);
        medics.clear();
        for(int s = 0; s < list.size; s++){
            Seq<Member> members = list.get(s).members;
            for(int i = 0; i < members.size; i++){
                Member m = members.get(i);
                m.patient = null;
                if(on && !m.unit.type.flying && healer(m.unit.type)) medics.add(m);
            }
        }

        for(int s = 0; s < list.size; s++){
            Squad squad = list.get(s);
            for(int i = 0; i < squad.members.size; i++){
                Member m = squad.members.get(i);
                if(m.medic != null) carryOn(squad, m, on, now);
                else if(on && !medics.isEmpty()) consider(squads, squad, m, now);
            }
        }

        //лекарь дожидается ближайшего из своих раненых
        for(int s = 0; s < list.size; s++){
            Seq<Member> members = list.get(s).members;
            for(int i = 0; i < members.size; i++){
                Member m = members.get(i);
                Member medic = m.medic;
                if(medic != null && (medic.patient == null
                    || m.unit.dst2(medic.unit) < medic.patient.unit.dst2(medic.unit))) medic.patient = m;
            }
        }
    }

    private static boolean standing(Squad squad){
        return squad.state != Squad.State.retreat && squad.state != Squad.State.charge && squad.role != Squad.Role.decoy;
    }

    private void consider(Squads squads, Squad squad, Member m, float now){
        Unit unit = m.unit;
        if(!standing(squad) || now < m.mendReadyAt || unit.type.flying || healer(unit.type)) return;
        float share = RotationRules.share(unit.health, unit.shield, unit.maxHealth);
        if(!RotationRules.wounded(share) || !m.owner.canRotate()
            || squads.raids.raiding(m.owner, unit) || !relieved(squad, m)) return;
        Member medic = nearestMedic(m);
        if(medic == null) return;
        m.medic = medic;
        m.mendSince = m.mendProgressAt = now;
        m.mendBest = share;
    }

    /** Есть ли рядом кому принять огонь: без этого смены нет, отходить стал бы последний боец. */
    private static boolean relieved(Squad squad, Member wounded){
        for(int i = 0; i < squad.members.size; i++){
            Member other = squad.members.get(i);
            if(other == wounded || other.medic != null || healer(other.unit.type) || !other.unit.hasWeapons()) continue;
            if(!RotationRules.wounded(RotationRules.share(other.unit.health, other.unit.shield, other.unit.maxHealth))
                && other.unit.within(wounded.unit, RotationRules.loseRadius)) return true;
        }
        return false;
    }

    private @Nullable Member nearestMedic(Member wounded){
        Unit unit = wounded.unit;
        Member best = null;
        float bestDistance = RotationRules.searchRadius * RotationRules.searchRadius;
        for(int i = 0; i < medics.size; i++){
            Member medic = medics.get(i);
            float distance = unit.dst2(medic.unit);
            if(distance <= bestDistance && serves(medic, wounded)){
                best = medic;
                bestDistance = distance;
            }
        }
        return best;
    }

    private static boolean serves(Member medic, Member wounded){
        Unit healer = medic.unit, unit = wounded.unit;
        //кораблю на сушу и пешему в море друг за другом не ходить
        return medic != wounded && healer.team == unit.team && healer.type.naval == unit.type.naval
            && RotationRules.useful(healing(healer.type, unit.maxHealth), shielding(healer.type), unit.maxHealth);
    }

    private void carryOn(Squad squad, Member m, boolean on, float now){
        Member medic = m.medic;
        Unit unit = m.unit;
        //лекарь пропал - на следующем обходе, может, найдётся другой
        if(!on || !standing(squad) || !medic.present() || medic.squad == null || !serves(medic, m)
            || !unit.within(medic.unit, RotationRules.loseRadius)){
            m.medic = null;
            return;
        }
        float share = RotationRules.share(unit.health, unit.shield, unit.maxHealth);
        float cover = shielding(medic.unit.type);
        if(RotationRules.recovered(share, cover > 0f && unit.shield >= cover - 0.5f)){
            m.medic = null;
            return;
        }
        if(share >= m.mendBest + RotationRules.progressStep){
            m.mendBest = share;
            m.mendProgressAt = now;
        }
        if(!m.owner.canRotate() || now - m.mendProgressAt >= RotationRules.stallTicks
            || now - m.mendSince >= RotationRules.maxStay){
            m.medic = null;
            m.mendReadyAt = now + RotationRules.cooldown;
        }
    }

    /** Лекарь, за спину которого этому раненому отходить, или null. */
    public @Nullable Unit medicOf(SquadMember owner, Unit unit){
        Member m = owner.member();
        Member medic = m.medic;
        return medic != null && m.unit == unit && medic.present() && brain.uses(Tactic.rotation) ? medic.unit : null;
    }

    /** Раненый, которого этому лекарю стоит дождаться, или null. */
    public @Nullable Unit patientOf(SquadMember owner, Unit unit){
        Member m = owner.member();
        Member patient = m.patient;
        if(patient == null || m.unit != unit || patient.medic != m || !patient.present()
            || !brain.uses(Tactic.rotation)) return null;
        return RotationRules.waits(unit.type.health, patient.unit.type.health) ? patient.unit : null;
    }
}
