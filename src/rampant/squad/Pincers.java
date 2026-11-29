package rampant.squad;

import arc.struct.*;
import arc.util.*;
import mindustry.ai.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.meta.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.util.*;

import static mindustry.Vars.*;

/**
 * Клещи: от идущего наземного отряда отделяется горстка самых дешёвых и шумит на обычной дороге,
 * а основные силы заходят с другой стороны - по дороге, посчитанной в обход первой. Сначала обход
 * только заказывается и проверяется; отряд делится, лишь когда ясно, что другая сторона есть.
 * Одновременно у команды не больше одних клещей: каждый обход - это отдельный расчёт маршрутов.
 */
public final class Pincers{
    private static final int maxPathLength = 4096;

    public static final class Plan{
        public final Team team;
        final int id, costType;
        final Squad flank;
        /** Приманка; null, пока обход только считается или когда её уже перебили. */
        @Nullable Squad decoy;
        /** Добавочная цена по крупным клеткам вдоль главной дороги. */
        final int[] band;
        /** Откуда тянули обе дороги и во что обошлась главная. */
        final int start;
        final long mainCost;
        float since, noiseAt = Member.never;
        boolean active;

        Plan(int id, Squad squad, int[] band, int start, long mainCost, float now){
            this.id = id;
            team = squad.team;
            costType = squad.kind;
            flank = squad;
            this.band = band;
            this.start = start;
            this.mainCost = mainCost;
            since = now;
        }

        public boolean active(){
            return active;
        }

        public Squad flank(){
            return flank;
        }

        public @Nullable Squad decoy(){
            return decoy;
        }
    }

    private final Brain brain;
    private final Seq<Plan> plans = new Seq<>();
    /** С какого момента команде снова можно затевать клещи. */
    private final IntFloatMap readyAt = new IntFloatMap();
    private final Seq<Member> pool = new Seq<>();
    private final ObjectSet<Unit> anchors = new ObjectSet<>();
    private int[] buffer;
    /** Растёт всегда: у нового обхода не должно быть шанса подхватить поле, посчитанное для старого. */
    private int nextId;

    Pincers(Brain brain){
        this.brain = brain;
    }

    public Seq<Plan> plans(){
        return plans;
    }

    /** Новая карта или тактики выключены: ролей ни у кого не остаётся. */
    void reset(){
        for(int i = plans.size - 1; i >= 0; i--) drop(plans.get(i));
        plans.clear();
        readyAt.clear();
    }

    /** Раз в обход отрядов, после подсчёта их сил и до решений. */
    void update(Squads squads, Seq<Squad> list, float now){
        if(!brain.uses(Tactic.pincers) || !brain.uses(Tactic.groundAvoid)){
            if(plans.size > 0) reset();
            return;
        }

        for(int i = plans.size - 1; i >= 0; i--){
            Plan plan = plans.get(i);
            if(plan.active) carryOn(plan, list, now);
            else evaluate(plan, squads, list, now);
        }

        for(int i = 0; i < list.size; i++){
            Squad squad = list.get(i);
            if(candidate(squad, now) && planOf(squad.team) == null && !squads.raids.busy(squad)
                && brain.director.allows(Maneuver.pincers, squad.team)) consider(squad, now);
        }
    }

    /** Выбран ли отряд под клещи, пусть обход ещё и считается: налётам его трогать нельзя. */
    boolean busy(Squad squad){
        for(int i = 0; i < plans.size; i++){
            if(plans.get(i).flank == squad) return true;
        }
        return false;
    }

    private boolean candidate(Squad squad, float now){
        return squad.role == Squad.Role.none && !squad.pincerChecked && squad.state == Squad.State.march
            && !squad.flying() && squad.kind != Pathfinder.costNaval && squad.eligible >= PincerRules.minSize
            && now - squad.born >= PincerRules.formTicks && now >= readyAt.get(squad.team.id, 0f);
    }

    /** Протягивает главную дорогу и, если есть смысл, заказывает обход. */
    private void consider(Squad squad, float now){
        Intel intel = brain.intel(squad.team);
        Unit lead = lead(squad);
        if(intel == null || lead == null) return;
        RouteField field = brain.routes.ground(squad.team, squad.kind, squad.toughness, true).field();
        if(!fits(field) || lead.tileOn() == null) return;

        int start = lead.tileX() + lead.tileY() * field.width;
        int count = field.trace(start, buffer());
        if(!reaches(field, count) || count < PincerRules.minPath){
            squad.pincerChecked = true;
            return;
        }
        //на пути никто не стреляет - отвлекать некого. Турели ещё могут появиться, так что не навсегда
        if(!underFire(intel, squad.toughness, field.width, count)) return;

        int[] band = PincerRules.band(buffer, count, field.width, intel.grid.width, intel.grid.height, IntelGrid.cellTiles);
        long cost = brain.routes.plainCost(intel, squad.kind, squad.toughness, buffer, count);
        Plan plan = new Plan(++nextId, squad, band, start, cost, now);
        plans.add(plan);
        squad.pincerChecked = true;
        //заказываем сразу: расчёт маршрутов идёт в этом же тике, сразу после отрядов
        request(plan, squad.toughness, true);
    }

    private Routes.Slot request(Plan plan, int toughness, boolean breaker){
        return brain.routes.flank(plan.team, plan.costType, toughness, breaker, plan.id, plan.band, plan.start);
    }

    /** Обход посчитан - решаем, делиться ли. */
    private void evaluate(Plan plan, Squads squads, Seq<Squad> list, float now){
        Squad squad = plan.flank;
        Intel intel = brain.intel(plan.team);
        if(intel == null || !list.contains(squad, true)
            || (squad.state != Squad.State.march && squad.state != Squad.State.gather)){
            abandon(plan, now);
            return;
        }
        if(!brain.director.allows(Maneuver.pincers, plan.team)){
            //пока считали обход, настроение сменилось или очки ушли на другое - отряд ещё проверим
            squad.pincerChecked = false;
            abandon(plan, now);
            return;
        }
        RouteField field = request(plan, squad.toughness, true).field();
        if(!fits(field)){
            if(now - plan.since > PincerRules.planTicks) abandon(plan, now);
            return;
        }

        int count = field.trace(plan.start, buffer());
        float shared = PincerRules.shared(buffer, count, field.width, plan.band, intel.grid.width, IntelGrid.cellTiles);
        if(!reaches(field, count) || !PincerRules.viable(plan.mainCost,
            brain.routes.plainCost(intel, plan.costType, squad.toughness, buffer, count), shared)
            || !split(plan, squads, list, now)){
            abandon(plan, now);
            return;
        }
        brain.director.pay(Maneuver.pincers, plan.team);
    }

    /** Отделяет приманку: самых дешёвых из тех, кто никого не прикрывает и кого никто не прикрывает. */
    private boolean split(Plan plan, Squads squads, Seq<Squad> list, float now){
        Squad squad = plan.flank;
        anchors.clear();
        for(int s = 0; s < list.size; s++){
            Seq<Member> members = list.get(s).members;
            for(int i = 0; i < members.size; i++){
                Unit anchor = members.get(i).anchor();
                if(anchor != null) anchors.add(anchor);
            }
        }
        pool.clear();
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            if(m.anchor() == null && !(Supports.auraReach(m.unit.type) > 0f) && !anchors.contains(m.unit)) pool.add(m);
        }

        int size = PincerRules.decoySize(squad.eligible);
        if(pool.size < size || squad.eligible - size < SquadRules.minToRally) return false;
        pool.sort(m -> m.unit.type.health);

        Squad decoy = new Squad(squad.team, squad.kind);
        decoy.born = now;
        decoy.role = Squad.Role.decoy;
        decoy.pincerChecked = true;
        for(int i = 0; i < size; i++){
            Member m = pool.get(i);
            squad.members.remove(m, true);
            decoy.members.add(m);
            m.squad = decoy;
            m.readyAt = Member.never;
        }
        pool.clear();
        list.add(decoy);

        squad.role = Squad.Role.flank;
        //копились на старой дороге - теперь идём другой
        squad.state = Squad.State.march;
        squad.rush = null;
        Squads.center(decoy);
        Squads.center(squad);
        squads.measure(decoy);
        squads.measure(squad);

        plan.decoy = decoy;
        plan.active = true;
        plan.since = now;
        return true;
    }

    private void carryOn(Plan plan, Seq<Squad> list, float now){
        Squad squad = plan.flank, decoy = plan.decoy;
        if(decoy != null){
            //приманку могли уже перебить - то, что она нашумела, не забывается
            plan.noiseAt = Math.max(plan.noiseAt, decoy.lastDanger);
            if(!list.contains(decoy, true)) plan.decoy = null;
        }
        boolean broken = !list.contains(squad, true) || squad.size() < 2
            || squad.state == Squad.State.retreat || squad.state == Squad.State.charge;
        boolean there = arrived(squad);
        if(!broken && !there && now - plan.since < PincerRules.activeTicks) return;
        //дошли до ядра - получилось, чем бы там ни кончилось; не дошли и развалились - нет;
        //а если просто вышло время, судить не о чем
        if(there || broken) brain.director.report(Maneuver.pincers, there);
        end(plan, now + PincerRules.cooldownTicks);
    }

    private static boolean arrived(Squad squad){
        Seq<Building> cores = indexer.getEnemy(squad.team, BlockFlag.core);
        for(int i = 0; i < cores.size; i++){
            Building core = cores.get(i);
            float dx = core.x - squad.x, dy = core.y - squad.y;
            if(dx * dx + dy * dy <= PincerRules.arriveDistance * PincerRules.arriveDistance) return true;
        }
        return false;
    }

    private void abandon(Plan plan, float now){
        end(plan, now + PincerRules.retryTicks);
    }

    private void end(Plan plan, float again){
        drop(plan);
        plans.remove(plan, true);
        readyAt.put(plan.team.id, again);
    }

    private static void drop(Plan plan){
        plan.flank.role = Squad.Role.none;
        if(plan.decoy != null) plan.decoy.role = Squad.Role.none;
        plan.active = false;
    }

    private @Nullable Plan planOf(Team team){
        for(int i = 0; i < plans.size; i++){
            if(plans.get(i).team == team) return plans.get(i);
        }
        return null;
    }

    private @Nullable Plan activeFor(Squad squad){
        for(int i = 0; i < plans.size; i++){
            Plan plan = plans.get(i);
            if(plan.active && plan.flank == squad) return plan;
        }
        return null;
    }

    /** Основным силам пора бить: приманка недавно была в бою, а своих на месте уже достаточно. */
    boolean strikeNow(Squad squad, float now){
        Plan plan = activeFor(squad);
        return plan != null && PincerRules.strikeNow(now - plan.noiseAt <= PincerRules.noiseTicks,
            squad.eligible, squad.ready);
    }

    /** Дорога в обход для этого юнита или null, если он идёт обычной. */
    public @Nullable Routes.Slot slot(SquadMember owner, Unit unit, int costType, int toughness){
        if(plans.isEmpty()) return null;
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit || squad.role != Squad.Role.flank || !brain.uses(Tactic.pincers)) return null;
        Plan plan = activeFor(squad);
        return plan == null || plan.costType != costType ? null : request(plan, toughness, Arms.breaker(unit));
    }

    /** Тот, кто ближе всех к середине: сама середина может оказаться в стене. */
    static @Nullable Unit lead(Squad squad){
        Unit lead = null;
        float best = Float.MAX_VALUE;
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            if(m.anchor() != null || m.tease != null) continue;
            float distance = m.unit.dst2(squad.x, squad.y);
            if(distance < best){
                best = distance;
                lead = m.unit;
            }
        }
        return lead;
    }

    private int[] buffer(){
        if(buffer == null) buffer = new int[maxPathLength];
        return buffer;
    }

    private static boolean fits(@Nullable RouteField field){
        return field != null && field.width == world.width() && field.height == world.height();
    }

    /** Дошла ли протянутая дорога до цели, а не упёрлась в тупик или в конец буфера. */
    private boolean reaches(RouteField field, int count){
        return count > 0 && field.dist[buffer[count - 1]] == 0;
    }

    private boolean underFire(Intel intel, int toughness, int width, int count){
        for(int i = 0; i < count; i++){
            if(SquadRules.dangerous(intel.grid.sample(intel.grid.routeGround,
                (buffer[i] % width) * tilesize, (buffer[i] / width) * tilesize), toughness)) return true;
        }
        return false;
    }
}
