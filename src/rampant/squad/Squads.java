package rampant.squad;

import arc.struct.*;
import arc.util.*;
import mindustry.entities.*;
import mindustry.entities.units.*;
import mindustry.game.*;
import mindustry.gen.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;

/**
 * Отряды врага: кто с кем идёт, когда копиться перед огнём и когда бить, кого прикрывают саппорты
 * и куда сбегаться на прорыв. Состав и решения пересматриваются несколько раз в секунду, а ИИ юнита
 * на каждом шаге только сообщает, что видит, и спрашивает, стоять ли ему.
 */
public class Squads{
    private static final float updateTicks = 15f;
    /** С какого расстояния отряд откликается на пролом и на зов (мировые единицы: 40 и 30 клеток). */
    public static final float breachAttract = 320f, callReach = 240f;
    /** Свои не дальше этого от разрушенной постройки - значит, это их пролом. */
    private static final float breachCredit = 200f;
    /** Дальше этого напрямик к пролому не бегут; ближе arriveRadius - уже добежали. */
    public static final float rushRange = 480f, arriveRadius = 40f;

    private final Brain brain;
    public final Hotspots hotspots = new Hotspots();
    private final Seq<Squad> list = new Seq<>();
    private final Supports supports = new Supports();
    private float now, timer;

    public Squads(Brain brain){
        this.brain = brain;
    }

    /** Новая карта. */
    public void reset(){
        release();
        hotspots.clear();
        now = timer = 0f;
    }

    private void release(){
        for(int i = 0; i < list.size; i++){
            Seq<Member> members = list.get(i).members;
            for(int j = 0; j < members.size; j++) forget(members.get(j));
        }
        list.clear();
    }

    private static void forget(Member m){
        m.squad = null;
        m.anchor = null;
    }

    public Seq<Squad> list(){
        return list;
    }

    /** Раз в тик из общего цикла мода. */
    public void update(float delta){
        now += delta;
        if(!brain.uses(Tactic.rally) && !brain.uses(Tactic.support) && !brain.uses(Tactic.callBreach)){
            if(list.size > 0) release();
            hotspots.clear();
            timer = 0f;
            return;
        }
        timer -= delta;
        if(timer > 0f) return;
        timer = updateTicks;
        long start = System.nanoTime();

        hotspots.expire(now);
        prune();
        enlist();
        merge();
        supports.assign(brain, list, now);
        for(int i = 0; i < list.size; i++){
            Squad squad = list.get(i);
            measure(squad);
        }
        //отставшие при атаке выходят из отрядов; новый отряд им найдётся в следующий обход
        for(int i = 0; i < list.size; i++) decide(list.get(i));
        brain.perf.squads.add(System.nanoTime() - start);
    }

    private static int kindOf(Unit unit){
        return unit.type.flying ? Squad.flyingKind : unit.type.flowfieldPathType;
    }

    private static float vitality(Unit unit){
        return unit.health + unit.shield;
    }

    private void prune(){
        for(int i = list.size - 1; i >= 0; i--){
            Squad squad = list.get(i);
            for(int j = squad.members.size - 1; j >= 0; j--){
                Member m = squad.members.get(j);
                if(m.present() && m.unit.team == squad.team && kindOf(m.unit) == squad.kind
                    && m.unit.within(squad.x, squad.y, SquadRules.leaveRadius)) continue;
                squad.members.remove(j);
                forget(m);
            }
            if(squad.members.isEmpty()){
                list.remove(i);
            }else{
                center(squad);
            }
        }
    }

    private static void center(Squad squad){
        float x = 0f, y = 0f;
        for(int i = 0; i < squad.members.size; i++){
            x += squad.members.get(i).unit.x;
            y += squad.members.get(i).unit.y;
        }
        squad.x = x / squad.members.size;
        squad.y = y / squad.members.size;
    }

    /** Новые юниты идут в ближайший подходящий отряд или заводят свой. */
    private void enlist(){
        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            UnitController controller = unit.controller();
            if(!(controller instanceof SquadMember owner) || unit.dead || !Brain.isAiTeam(unit.team)) continue;
            Member m = owner.member();
            if(m.squad != null) continue;
            m.unit = unit;

            int kind = kindOf(unit);
            Squad best = null;
            float bestDistance = SquadRules.joinRadius * SquadRules.joinRadius;
            for(int s = 0; s < list.size; s++){
                Squad squad = list.get(s);
                //к уже ударившим не присоединяются: новички сначала соберутся сами
                if(squad.team != unit.team || squad.kind != kind || squad.state == Squad.State.assault
                    || squad.members.size >= SquadRules.maxSize) continue;
                float distance = unit.dst2(squad.x, squad.y);
                if(distance <= bestDistance){
                    bestDistance = distance;
                    best = squad;
                }
            }
            if(best == null){
                best = new Squad(unit.team, kind);
                list.add(best);
            }
            join(best, m);
        }
    }

    private void join(Squad squad, Member m){
        int n = squad.members.size;
        squad.x = (squad.x * n + m.unit.x) / (n + 1);
        squad.y = (squad.y * n + m.unit.y) / (n + 1);
        squad.members.add(m);
        m.squad = squad;
        m.vitality = vitality(m.unit);
        m.readyAt = Member.never;
    }

    /** Идущие рядом мелкие группы объединяются, иначе по двое-трое они бы никогда не накопили сил. */
    private void merge(){
        float reach = SquadRules.joinRadius / 2f;
        for(int i = 0; i < list.size; i++){
            Squad a = list.get(i);
            if(a.state != Squad.State.march) continue;
            for(int k = list.size - 1; k > i; k--){
                Squad b = list.get(k);
                if(b.state != Squad.State.march || b.team != a.team || b.kind != a.kind
                    || a.members.size + b.members.size > SquadRules.maxSize) continue;
                float dx = a.x - b.x, dy = a.y - b.y;
                if(dx * dx + dy * dy > reach * reach) continue;
                for(int j = 0; j < b.members.size; j++){
                    Member m = b.members.get(j);
                    a.members.add(m);
                    m.squad = a;
                }
                a.lastDanger = Math.max(a.lastDanger, b.lastDanger);
                a.lastFront = Math.max(a.lastFront, b.lastFront);
                list.remove(k);
                center(a);
            }
        }
    }

    private void measure(Squad squad){
        int light = 0, medium = 0, heavy = 0, count = 0, ready = 0;
        float health = 0f, hitSize = 0f;
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            Unit unit = m.unit;
            int own = ThreatCost.toughness(unit.type.health);
            if(dangerousAt(squad.team, squad.flying(), own, unit.x, unit.y)) squad.lastDanger = now;

            float vitality = vitality(unit);
            if(m.anchor() == null){
                if(vitality < m.vitality) squad.lost += m.vitality - vitality;
                count++;
                health += unit.maxHealth;
                hitSize += unit.hitSize;
                if(own == ThreatCost.light) light++;
                else if(own == ThreatCost.medium) medium++;
                else heavy++;
                if(now - m.readyAt <= SquadRules.freshTicks) ready++;
            }
            m.vitality = vitality;
        }
        squad.eligible = count;
        squad.ready = ready;
        squad.totalHealth = health;
        squad.meanHitSize = count == 0 ? 0f : hitSize / count;
        //одни прикрывающие саппорты - живучесть остаётся прежней
        if(count > 0) squad.toughness = SquadRules.medianToughness(light, medium, heavy);
    }

    private void decide(Squad squad){
        boolean answering = brain.uses(Tactic.callBreach);
        squad.rush = answering && !squad.flying() ? breachFor(squad) : null;

        if(squad.state == Squad.State.gather){
            if(!brain.uses(Tactic.rally)){
                squad.state = Squad.State.march;
            }else if(answering && (breachFor(squad) != null || helpWanted(squad.team, earX(squad), earY(squad)))){
                //кто-то уже дерётся или гибнет рядом - ждать отставших некогда, идут все
                attack(squad, false);
            }else{
                SquadRules.Verdict verdict = SquadRules.rally(squad.eligible, squad.ready,
                    now - squad.lastFront <= SquadRules.frontLostTicks, now - squad.since, squad.lost, squad.totalHealth);
                if(verdict == SquadRules.Verdict.attack) attack(squad, true);
                else if(verdict == SquadRules.Verdict.cancel) squad.state = Squad.State.march;
            }
        }else if(squad.state == Squad.State.assault
            && SquadRules.calmedDown(now - squad.since, now - squad.lastDanger)){
            squad.state = Squad.State.march;
        }
    }

    private void attack(Squad squad, boolean leaveStragglers){
        squad.state = Squad.State.assault;
        squad.since = squad.lastDanger = now;
        if(!leaveStragglers) return;
        //кого не дождались, тот не часть этой волны: соберётся с такими же отставшими
        for(int i = squad.members.size - 1; i >= 0; i--){
            Member m = squad.members.get(i);
            if(m.anchor() != null || now - m.readyAt <= SquadRules.freshTicks
                || m.unit.within(squad.rallyX, squad.rallyY, SquadRules.joinRadius)) continue;
            squad.members.remove(i);
            forget(m);
        }
    }

    /** Копящийся отряд слышит проломы и зовы с точки сбора: застрявшие вдали оттягивали бы его середину. */
    private static float earX(Squad squad){
        return squad.state == Squad.State.gather ? squad.rallyX : squad.x;
    }

    private static float earY(Squad squad){
        return squad.state == Squad.State.gather ? squad.rallyY : squad.y;
    }

    private @Nullable Hotspots.Spot breachFor(Squad squad){
        int team = squad.team.id;
        Hotspots.Spot breach = hotspots.nearest(Hotspots.Kind.breach, team, earX(squad), earY(squad), breachAttract);
        if(breach != null) return breach;
        //зовут оттуда, где свои уже пробились: идём туда
        Hotspots.Spot call = hotspots.nearest(Hotspots.Kind.call, team, earX(squad), earY(squad), callReach);
        return call == null ? null : hotspots.nearest(Hotspots.Kind.breach, team, call.x(), call.y(), breachAttract);
    }

    private boolean helpWanted(Team team, float x, float y){
        return hotspots.nearest(Hotspots.Kind.call, team.id, x, y, callReach) != null;
    }

    /**
     * Опасно ли в этой точке юнитам такой живучести. По памяти об огне: только что замолчавшая турель
     * ещё считается, поэтому под неё не встают ждать.
     */
    public boolean dangerousAt(Team team, boolean air, int toughness, float x, float y){
        Intel intel = brain.intel(team);
        if(intel == null) return false;
        return SquadRules.dangerous(intel.grid.sample(air ? intel.grid.routeAir : intel.grid.routeGround, x, y), toughness);
    }

    /**
     * Стреляют ли туда прямо сейчас. Так смотрят на фронт: опустевшие турели - окно, и копиться перед ними
     * незачем. Короткие перерывы в подаче патронов прощает frontLostTicks.
     */
    public boolean firingAt(Team team, boolean air, int toughness, float x, float y){
        Intel intel = brain.intel(team);
        if(intel == null) return false;
        return SquadRules.dangerous(intel.grid.sample(air ? intel.grid.air : intel.grid.ground, x, y), toughness);
    }

    /** По какой живучести юнит оценивает огонь: отряд решает сообща. */
    public int toughnessFor(SquadMember owner, Unit unit){
        Squad squad = owner.member().squad;
        return squad != null ? squad.toughness : ThreatCost.toughness(unit.type.health);
    }

    /**
     * Шаг юнита по дороге: сообщает, что он видит, и спрашивает, стоять ли.
     *
     * @param safeHere там, где он сейчас, огонь не достаёт
     * @param front    чуть дальше по его дороге уже стреляют
     * @return true - стоять и ждать своих
     */
    public boolean hold(SquadMember owner, Unit unit, boolean safeHere, boolean front){
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit) return false;
        if(front) squad.lastFront = squad.lastDanger = now;
        //под огнём не стоят никогда
        if(!safeHere || m.anchor() != null || !brain.uses(Tactic.rally)) return false;

        if(squad.state == Squad.State.march){
            if(!front || squad.eligible < SquadRules.minToRally) return false;
            if(brain.uses(Tactic.callBreach) && (squad.rush != null || helpWanted(squad.team, unit.x, unit.y))) return false;
            startGather(squad, unit.x, unit.y);
        }else if(squad.state != Squad.State.gather
            || !(front || unit.within(squad.rallyX, squad.rallyY, squad.rallyRadius))){
            return false;
        }
        m.readyAt = now;
        //наземный, дошедший до края круга, уже «на месте», но подтягивается ближе: замри он на краю,
        //при ударе стартовал бы позади всех. Летающие и так кружат у самой точки сбора
        return front || squad.flying() || unit.within(squad.rallyX, squad.rallyY, squad.rallyRadius * 0.5f);
    }

    private void startGather(Squad squad, float x, float y){
        squad.state = Squad.State.gather;
        squad.rallyX = x;
        squad.rallyY = y;
        squad.rallyRadius = SquadRules.rallyRadius(squad.eligible, squad.meanHitSize);
        squad.since = squad.lastFront = now;
        squad.lost = 0f;
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            if(m.present()) m.vitality = vitality(m.unit);
        }
    }

    /** Пролом, к которому этому юниту стоит бежать напрямик, или null. */
    public @Nullable Hotspots.Spot rushTarget(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit || squad.rush == null || m.anchor() != null
            || !brain.uses(Tactic.callBreach)) return null;
        Hotspots.Spot spot = squad.rush;
        if(m.rushDone == spot.id) return null;
        if(unit.within(spot.x(), spot.y(), arriveRadius)){
            m.rushDone = spot.id;
            return null;
        }
        return unit.within(spot.x(), spot.y(), rushRange) ? spot : null;
    }

    /** Погиб кто-то из врагов игрока. */
    public void unitLost(Unit unit){
        if(unit.controller() instanceof SquadMember owner){
            Member m = owner.member();
            Squad squad = m.squad;
            if(squad != null && m.unit == unit){
                if(squad.state == Squad.State.gather && m.anchor() == null) squad.lost += m.vitality;
                squad.members.remove(m, true);
                forget(m);
            }
        }
        if(!brain.uses(Tactic.callBreach) || !Brain.isAiTeam(unit.team)) return;
        if(dangerousAt(unit.team, unit.type.flying, ThreatCost.toughness(unit.type.health), unit.x, unit.y)){
            hotspots.add(Hotspots.Kind.call, unit.team.id, unit.x, unit.y,
                1f + (float)Math.sqrt(unit.type.health) / 20f, now);
        }
    }

    /** Разрушена какая-то постройка: если рядом враги её владельца, это их пролом. */
    public void buildingLost(Building build){
        if(!brain.uses(Tactic.callBreach) || build.team == Team.derelict) return;
        for(int i = 0; i < brain.intels.size; i++){
            Team team = brain.intels.get(i).team;
            if(team == build.team) continue;
            boolean[] near = {false};
            Units.nearby(team, build.x, build.y, breachCredit, unit -> near[0] = true);
            if(near[0]) hotspots.add(Hotspots.Kind.breach, team.id, build.x, build.y, 1f, now);
        }
    }
}
