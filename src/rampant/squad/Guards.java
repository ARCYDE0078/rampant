package rampant.squad;

import arc.struct.*;
import arc.util.*;
import mindustry.ai.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;

/**
 * Защита своей базы. Игра сообщает о каждом попадании по постройке; набралось на тревогу - свободные
 * отряды поблизости получают роль защитников. Когда стихает или выходит срок, они идут дальше своей дорогой.
 */
public final class Guards{
    /** Что творится с постройками одной команды. */
    public static final class Alarm{
        public final Team team;
        private final Seq<Squad> squads = new Seq<>();
        private int hits;
        private float lastHit = Member.never, since, readyAt;
        private boolean active;
        /** Где попали в последний раз. */
        private float x, y;
        /** Кто бил в последний раз: юнит или турель противника. */
        private @Nullable Teamc attacker;

        private Alarm(Team team){
            this.team = team;
        }

        /** Позваны ли сейчас защитники. */
        public boolean active(){
            return active;
        }

        public float x(){
            return x;
        }

        public float y(){
            return y;
        }

        /** Только для чтения. */
        public Seq<Squad> squads(){
            return squads;
        }

        /** Обидчик, пока он жив, виден и крутится рядом с разбитым, иначе null. */
        public @Nullable Teamc foe(){
            Teamc foe = attacker;
            if(foe == null || !enemy(team, foe)) return null;
            if(foe instanceof Unit unit && (!unit.isAdded() || unit.dead || !unit.targetable(team) || unit.inFogTo(team))){
                return null;
            }
            if(foe instanceof Building build && !build.isValid()) return null;
            return foe.within(x, y, GuardRules.leash) ? foe : null;
        }
    }

    private final Brain brain;
    private final Seq<Alarm> list = new Seq<>();

    Guards(Brain brain){
        this.brain = brain;
    }

    public Seq<Alarm> list(){
        return list;
    }

    /** Новая карта или тактика выключена. */
    void reset(){
        for(int i = 0; i < list.size; i++) release(list.get(i));
        list.clear();
    }

    /** Пуля попала по постройке. Зовётся очень часто, поэтому здесь только запоминаем. */
    void damaged(Building build, Bullet source, float now){
        if(!enemy(build.team, source) || brain.intel(build.team) == null) return;
        Alarm alarm = alarmOf(build.team);
        alarm.hits = GuardRules.hits(alarm.hits, now - alarm.lastHit, build.dead());
        alarm.lastHit = now;
        alarm.x = build.x;
        alarm.y = build.y;
        if((source.owner instanceof Unit || source.owner instanceof Building)
            && source.owner instanceof Teamc owner && enemy(build.team, owner)) alarm.attacker = owner;
    }

    /** Раз в обход отрядов, до клещей и налётов: защита важнее новых затей. */
    void update(Squads squads, Seq<Squad> all, float now){
        if(!brain.uses(Tactic.guard)){
            if(list.size > 0) reset();
            return;
        }
        for(int i = 0; i < list.size; i++){
            Alarm alarm = list.get(i);
            if(alarm.active){
                prune(alarm, all);
                if(alarm.squads.isEmpty() || GuardRules.over(now - alarm.lastHit, now - alarm.since)){
                    release(alarm);
                    alarm.hits = 0;
                    alarm.readyAt = now + GuardRules.cooldown;
                }
            }else if(now >= alarm.readyAt && GuardRules.alarmed(alarm.hits, now - alarm.lastHit)){
                call(squads, alarm, all, now);
            }
        }
    }

    /** Тревога, на которую идёт этот юнит, или null. */
    public @Nullable Alarm order(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        //отступающему отряду не до защиты, даже если тревогу ещё не успели пересмотреть
        if(squad == null || m.unit != unit || squad.role != Squad.Role.guard || squad.state != Squad.State.march
            || !brain.uses(Tactic.guard)) return null;
        for(int i = 0; i < list.size; i++){
            Alarm alarm = list.get(i);
            if(alarm.active && alarm.squads.contains(squad, true)) return alarm;
        }
        return null;
    }

    /** Умеет ли такой юнит бить по этому обидчику; никого не видно - годится любой. */
    public static boolean hits(UnitType type, @Nullable Teamc foe){
        if(foe == null) return true;
        return foe instanceof Unit unit && unit.isFlying() ? type.targetAir : type.targetGround;
    }

    private static boolean enemy(Team team, Teamc other){
        return other.team() != team && other.team() != Team.derelict;
    }

    private Alarm alarmOf(Team team){
        for(int i = 0; i < list.size; i++){
            if(list.get(i).team == team) return list.get(i);
        }
        Alarm alarm = new Alarm(team);
        list.add(alarm);
        return alarm;
    }

    private static void release(Alarm alarm){
        for(int i = 0; i < alarm.squads.size; i++){
            Squad squad = alarm.squads.get(i);
            if(squad.role == Squad.Role.guard) squad.role = Squad.Role.none;
        }
        alarm.squads.clear();
        alarm.active = false;
    }

    /** Погибшие и те, кому пришлось уносить ноги, из защитников выбывают. */
    private static void prune(Alarm alarm, Seq<Squad> all){
        for(int i = alarm.squads.size - 1; i >= 0; i--){
            Squad squad = alarm.squads.get(i);
            if(all.contains(squad, true) && squad.role == Squad.Role.guard && squad.state == Squad.State.march) continue;
            if(squad.role == Squad.Role.guard) squad.role = Squad.Role.none;
            alarm.squads.remove(i);
        }
    }

    private void call(Squads squads, Alarm alarm, Seq<Squad> all, float now){
        Teamc foe = alarm.foe();
        while(alarm.squads.size < GuardRules.maxSquads){
            Squad best = null;
            float bestDistance = GuardRules.radius * GuardRules.radius;
            for(int i = 0; i < all.size; i++){
                Squad squad = all.get(i);
                if(!free(squads, squad, alarm.team) || !able(squad, foe)) continue;
                float dx = squad.x - alarm.x, dy = squad.y - alarm.y;
                if(dx * dx + dy * dy <= bestDistance){
                    bestDistance = dx * dx + dy * dy;
                    best = squad;
                }
            }
            if(best == null) break;
            best.role = Squad.Role.guard;
            best.rush = null;
            alarm.squads.add(best);
        }
        //звать оказалось некого - смотрим ещё, пока бьют
        if(alarm.squads.isEmpty()) return;
        alarm.active = true;
        alarm.since = now;
    }

    /** Копящихся, ударивших, отступающих и занятых своей задачей не трогают. */
    private static boolean free(Squads squads, Squad squad, Team team){
        return squad.team == team && squad.state == Squad.State.march && squad.role == Squad.Role.none
            //корабли к постройкам на суше не подойдут
            && squad.kind != Pathfinder.costNaval
            && !squads.raids.busy(squad) && !squads.pincers.busy(squad);
    }

    private static boolean able(Squad squad, @Nullable Teamc foe){
        int fighters = 0, canHit = 0;
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            //саппорт пойдёт за опекаемым, смертники и перевозчики за приказом не пойдут
            if(m.anchor() != null || !m.owner.canGuard() || !m.unit.hasWeapons()) continue;
            fighters++;
            if(hits(m.unit.type, foe)) canHit++;
        }
        return GuardRules.able(canHit, fighters);
    }
}
