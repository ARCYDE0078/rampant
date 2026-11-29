package rampant.squad;

import arc.math.*;
import arc.struct.*;
import mindustry.entities.abilities.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import rampant.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Кто поддерживает своих аурой и за кем ему ходить. */
public final class Supports{
    /** Как часто пересматривать уже сделанный выбор, в тиках. */
    private static final float reviewTicks = 120f;
    private static final int shoreSamples = 8;

    private final IntIntMap followers = new IntIntMap();
    private final Seq<Member> supports = new Seq<>(), candidates = new Seq<>();

    /**
     * Радиус ауры, помогающей соседям: лечение, щит или усиление. 0 - юнит не саппорт.
     * Читается из типа каждый раз: патчи карты могут менять способности.
     */
    public static float auraReach(UnitType type){
        float reach = 0f;
        for(int i = 0; i < type.abilities.size; i++){
            Ability ability = type.abilities.get(i);
            if(ability instanceof RepairFieldAbility repair) reach = Math.max(reach, repair.range);
            else if(ability instanceof ShieldRegenFieldAbility shield) reach = Math.max(reach, shield.range);
            else if(ability instanceof StatusFieldAbility status) reach = Math.max(reach, status.range);
        }
        return reach;
    }

    /** Раздаёт саппортам опекаемых. Все участники в списке уже проверены. */
    void assign(Brain brain, Seq<Squad> squads, float now){
        supports.clear();
        candidates.clear();
        followers.clear();
        boolean on = brain.uses(Tactic.support);

        for(int s = 0; s < squads.size; s++){
            Seq<Member> members = squads.get(s).members;
            for(int i = 0; i < members.size; i++){
                Member m = members.get(i);
                //ходить за кем-то умеет только наземный ИИ
                if(on && !m.unit.type.flying && auraReach(m.unit.type) > 0f){
                    supports.add(m);
                }else{
                    m.anchor = null;
                    //за летающими по земле не угнаться; саппорты друг за другом не ходят. За приманкой
                    //клещей - тоже: она идёт шуметь, и саппорт ушёл бы за ней от основных сил
                    if(on && !m.unit.type.flying && m.medic == null && m.tease == null
                        && squads.get(s).role != Squad.Role.decoy){
                        candidates.add(m);
                    }
                }
            }
        }

        for(int i = 0; i < supports.size; i++){
            Member m = supports.get(i);
            Unit anchor = m.anchor();
            //опекаемый ушёл лечиться или дразнить турель - саппорт остаётся со здоровыми
            if(anchor != null && !away(anchor)
                && anchor.within(m.unit, Anchoring.searchRadius * Anchoring.switchRatio)){
                followers.increment(anchor.id);
            }else{
                m.anchor = null;
            }
        }

        for(int i = 0; i < supports.size; i++){
            Member m = supports.get(i);
            Unit current = m.anchor;
            if(current != null && now - m.anchorAt < reviewTicks) continue;
            if(current != null) followers.increment(current.id, -1);
            m.anchor = choose(m.unit, current);
            m.anchorAt = now;
            if(m.anchor != null) followers.increment(m.anchor.id);
        }
    }

    /** Ушёл ли от отряда по своим делам. */
    private static boolean away(Unit unit){
        if(!(unit.controller() instanceof SquadMember owner)) return false;
        return owner.member().medic != null || owner.member().tease != null;
    }

    private Unit choose(Unit support, Unit current){
        float reach = auraReach(support.type);
        Unit best = null;
        float bestScore = 0f;
        for(int i = 0; i < candidates.size; i++){
            Unit unit = candidates.get(i).unit;
            if(unit.team != support.team || !suits(support, unit, reach)
                || !unit.within(support, Anchoring.searchRadius)) continue;
            float score = score(support, unit);
            if(score > bestScore){
                bestScore = score;
                best = unit;
            }
        }

        if(current != null && suits(support, current, reach)){
            if(best == null || bestScore < score(support, current) * Anchoring.switchRatio) return current;
        }
        return best;
    }

    private float score(Unit support, Unit anchor){
        return Anchoring.score(anchor.type.health, followers.get(anchor.id, 0), support.dst(anchor));
    }

    private static boolean suits(Unit support, Unit anchor, float reach){
        if(!Anchoring.strongEnough(anchor.type.health, support.type.health)) return false;
        //кораблю за сухопутным ходить есть смысл, только пока с воды до него достаёт аура
        return !support.type.naval || anchor.type.naval || waterNear(anchor, reach + anchor.hitSize / 2f - tilesize / 2f);
    }

    private static boolean waterNear(Unit unit, float radius){
        if(liquid(unit.x, unit.y)) return true;
        for(int i = 0; i < shoreSamples; i++){
            float angle = i * 360f / shoreSamples;
            if(liquid(unit.x + Angles.trnsx(angle, radius), unit.y + Angles.trnsy(angle, radius))) return true;
        }
        return false;
    }

    private static boolean liquid(float x, float y){
        Tile tile = world.tileWorld(x, y);
        return tile != null && !tile.solid() && tile.floor().isLiquid;
    }
}
