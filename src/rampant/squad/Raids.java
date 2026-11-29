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
 * Налёты (диверсии): отдельный отряд идёт громить то, на чём держится оборона, - опустевшие турели,
 * питание, подвоз боеприпасов - или просто самое шумное производство. Что именно, говорит разведка
 * ({@link RaidIntel}). Сначала дорога только заказывается и проверяется; отряд выделяется, лишь когда
 * ясно, что дойти можно и крюк того стоит. У команды не больше одного налёта по земле и одного по воздуху:
 * каждый - это отдельный расчёт маршрутов, да и основные силы должны оставаться основными.
 */
public final class Raids{
    private static final int maxPathLength = 4096;

    public static final class Plan{
        public final Team team;
        public final boolean air;
        final int id, costType;
        /** До раздела - отряд, из которого пойдут налётчики, после - сами налётчики. */
        Squad squad;
        /** Цели: позиции построек, а рядом - какой там был блок и почему он в целях. */
        final IntSeq targets = new IntSeq(), blocks = new IntSeq(), kinds = new IntSeq();
        /** Клетка крупной сетки в середине скопления и её центр. */
        final int cell;
        final float x, y;
        /** Откуда тянуть дорогу: клетка карты для земли, крупная клетка для воздуха. */
        final int start;
        /** Во что обходится дорога отсюда к ядру (только для земли). */
        final long mainCost;
        float since, timeout;
        boolean active;
        /** Сколько целей разрушено, пока налёт идёт. */
        int destroyed;

        Plan(int id, Squad squad, RaidIntel.Cluster cluster, int start, long mainCost, float now){
            this.id = id;
            this.squad = squad;
            team = squad.team;
            air = squad.flying();
            costType = squad.kind;
            cell = cluster.cell;
            x = cluster.x;
            y = cluster.y;
            this.start = start;
            this.mainCost = mainCost;
            since = now;
        }

        public boolean active(){
            return active;
        }

        public Squad squad(){
            return squad;
        }

        /** Только для чтения. */
        public IntSeq targets(){
            return targets;
        }

        public float x(){
            return x;
        }

        public float y(){
            return y;
        }
    }

    private static final RaidIntel.Kind[] allKinds = RaidIntel.Kind.values();

    private final Brain brain;
    private final Seq<Plan> plans = new Seq<>();
    /** С какого момента снова можно: ключ - команда и род войск. */
    private final IntFloatMap readyAt = new IntFloatMap();
    /** Клетки, налёт на которые недавно не вышел: клетка -> с какого момента снова можно. */
    private final IntMap<IntFloatMap> rejected = new IntMap<>();
    private final Seq<Member> pool = new Seq<>();
    private final ObjectSet<Unit> anchors = new ObjectSet<>();
    private int[] buffer;
    /** Растёт всегда: новый налёт не должен подхватить поле, посчитанное для старого. */
    private int nextId;

    Raids(Brain brain){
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
        rejected.clear();
    }

    /** Выбран ли отряд под налёт, пусть дорога ещё и не посчитана: клещам его трогать нельзя. */
    boolean busy(Squad squad){
        for(int i = 0; i < plans.size; i++){
            if(plans.get(i).squad == squad) return true;
        }
        return false;
    }

    /** Раз в обход отрядов, после клещей и до решений. */
    void update(Squads squads, Seq<Squad> list, float now){
        if(!brain.uses(Tactic.sabotage)){
            if(plans.size > 0) reset();
            return;
        }

        for(int i = plans.size - 1; i >= 0; i--){
            Plan plan = plans.get(i);
            if(!allowed(plan.air)) end(plan, now + RaidRules.retryTicks);
            else if(plan.active) carryOn(plan, list, now);
            else evaluate(plan, squads, list, now);
        }

        for(int i = 0; i < list.size; i++){
            Squad squad = list.get(i);
            if(candidate(squads, squad, now)) consider(squad, now);
        }
    }

    /** Налёт ходит по тихим дорогам, поэтому без обхода турелей он не имеет смысла. */
    private boolean allowed(boolean air){
        return brain.uses(air ? Tactic.airAvoid : Tactic.groundAvoid);
    }

    private static int key(Team team, boolean air){
        return team.id * 2 + (air ? 1 : 0);
    }

    private boolean candidate(Squads squads, Squad squad, float now){
        return squad.role == Squad.Role.none && squad.state == Squad.State.march && squad.kind != Pathfinder.costNaval
            && allowed(squad.flying()) && squad.eligible >= RaidRules.minRaiders
            && now - squad.born >= RaidRules.formTicks && now >= readyAt.get(key(squad.team, squad.flying()), 0f)
            && !busy(squad) && !squads.pincers.busy(squad) && planFor(squad.team, squad.flying()) == null
            && brain.director.allows(Maneuver.raid, squad.team);
    }

    /** Ищет цель, достойную этого отряда, и заказывает к ней дорогу. */
    private void consider(Squad squad, float now){
        Intel intel = brain.intel(squad.team);
        Unit lead = Pincers.lead(squad);
        if(intel == null || lead == null || intel.raids.marks.isEmpty()) return;
        gather(squad);
        boolean enough = RaidRules.raiders(squad.size(), pool.size) > 0;
        pool.clear();
        if(!enough) return;

        boolean air = squad.flying();
        IntFloatMap skip = rejectedBy(squad.team, air);
        RaidIntel.Cluster cluster = intel.raids.best(air, squad.toughness, squad.x, squad.y, skip, now);
        if(cluster == null) return;

        int start;
        long mainCost = 0;
        if(air){
            //крюк по воздуху виден сразу: незачем и считать поле
            if(!RaidRules.worthFlying(coreDistance(squad), distance(squad, cluster.x, cluster.y))){
                shun(intel, squad.team, air, cluster.cell, now + RaidRules.rejectTicks);
                return;
            }
            start = intel.grid.index(lead.x, lead.y);
        }else{
            RouteField main = brain.routes.ground(squad.team, squad.kind, squad.toughness, true).field();
            if(!fits(main) || lead.tileOn() == null) return;
            start = lead.tileX() + lead.tileY() * main.width;
            int count = main.trace(start, buffer());
            //без дороги к ядру сравнивать не с чем: тогда хватит и того, что до цели можно дойти
            mainCost = reaches(main, count)
                ? brain.routes.plainCost(intel, squad.kind, squad.toughness, buffer, count) : Integer.MAX_VALUE;
        }

        Plan plan = new Plan(++nextId, squad, cluster, start, mainCost, now);
        Seq<RaidIntel.Mark> marks = intel.raids.targets(cluster);
        for(int i = 0; i < marks.size; i++){
            RaidIntel.Mark mark = marks.get(i);
            plan.targets.add(mark.pos);
            plan.blocks.add(mark.block);
            plan.kinds.add(mark.kind.ordinal());
        }
        validate(plan, intel);
        if(plan.targets.isEmpty()){
            shun(intel, squad.team, air, cluster.cell, now + RaidRules.retryTicks);
            return;
        }
        plans.add(plan);
        //заказываем сразу: расчёт маршрутов идёт в этом же тике, сразу после отрядов
        request(plan, squad.toughness, true);
    }

    private Routes.Slot request(Plan plan, int toughness, boolean breaker){
        return brain.routes.raid(plan.team, plan.air, plan.costType, toughness, breaker, plan.id, plan.targets,
            plan.start);
    }

    /** Убирает цели, которых больше нет или которые перестали быть целями. */
    private static void validate(Plan plan, Intel intel){
        for(int i = plan.targets.size - 1; i >= 0; i--){
            if(intel.raids.stands(plan.targets.get(i), plan.blocks.get(i), allKinds[plan.kinds.get(i)])) continue;
            plan.targets.removeIndex(i);
            plan.blocks.removeIndex(i);
            plan.kinds.removeIndex(i);
        }
    }

    /** Дорога посчитана - решаем, идти ли. */
    private void evaluate(Plan plan, Squads squads, Seq<Squad> list, float now){
        Squad squad = plan.squad;
        Intel intel = brain.intel(plan.team);
        if(intel == null || !list.contains(squad, true) || squad.role != Squad.Role.none
            || (squad.state != Squad.State.march && squad.state != Squad.State.gather)){
            end(plan, now + RaidRules.retryTicks);
            return;
        }
        //пока считали дорогу, настроение сменилось или очки ушли на другое
        if(!brain.director.allows(Maneuver.raid, plan.team)){
            end(plan, now + RaidRules.retryTicks);
            return;
        }
        validate(plan, intel);
        if(plan.targets.isEmpty()){
            end(plan, now + RaidRules.retryTicks);
            return;
        }

        RouteField field = request(plan, squad.toughness, true).field();
        if(field == null || (!plan.air && !fits(field))){
            if(now - plan.since > RaidRules.planTicks) reject(intel, plan, now);
            return;
        }

        float length;
        if(plan.air){
            length = distance(squad, plan.x, plan.y);
        }else{
            int count = field.trace(plan.start, buffer());
            if(!reaches(field, count) || !RaidRules.worthWalking(plan.mainCost,
                brain.routes.plainCost(intel, plan.costType, squad.toughness, buffer, count))){
                reject(intel, plan, now);
                return;
            }
            length = count * (float)tilesize;
        }
        if(!split(plan, squads, list, length, now)){
            end(plan, now + RaidRules.retryTicks);
            return;
        }
        brain.director.pay(Maneuver.raid, plan.team);
    }

    /** Кто в отряде годится в налётчики: не прикрывает, не прикрыт, и есть чем ломать постройки. */
    private void gather(Squad squad){
        anchors.clear();
        for(int i = 0; i < squad.members.size; i++){
            Unit anchor = squad.members.get(i).anchor();
            if(anchor != null) anchors.add(anchor);
        }
        pool.clear();
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            if(m.anchor() == null && !(Supports.auraReach(m.unit.type) > 0f) && !anchors.contains(m.unit)
                && m.owner.canRaid()) pool.add(m);
        }
    }

    /** Выделяет налётчиков - самых быстрых. Маленький отряд уходит целиком. */
    private boolean split(Plan plan, Squads squads, Seq<Squad> list, float length, float now){
        Squad squad = plan.squad;
        gather(squad);
        int count = RaidRules.raiders(squad.size(), pool.size);
        if(count == 0){
            pool.clear();
            return false;
        }

        Squad raiders = squad;
        if(count < pool.size){
            pool.sort(m -> -m.unit.type.speed);
            raiders = new Squad(squad.team, squad.kind);
            raiders.born = now;
            raiders.toughness = squad.toughness;
            for(int i = 0; i < count; i++){
                Member m = pool.get(i);
                squad.members.remove(m, true);
                raiders.members.add(m);
                m.squad = raiders;
                m.readyAt = Member.never;
            }
            list.add(raiders);
            Squads.center(raiders);
            Squads.center(squad);
            squads.measure(raiders);
            squads.measure(squad);
        }
        pool.clear();

        float slowest = Float.MAX_VALUE;
        for(int i = 0; i < raiders.members.size; i++){
            slowest = Math.min(slowest, raiders.members.get(i).unit.type.speed);
        }
        raiders.role = Squad.Role.raid;
        raiders.pincerChecked = true;
        //копились на старой дороге - теперь идём другой
        raiders.state = Squad.State.march;
        raiders.rush = null;

        plan.squad = raiders;
        plan.active = true;
        plan.since = now;
        plan.timeout = RaidRules.activeTicks(length, slowest);
        return true;
    }

    private void carryOn(Plan plan, Seq<Squad> list, float now){
        Squad squad = plan.squad;
        Intel intel = brain.intel(plan.team);
        if(intel != null) validate(plan, intel);

        boolean gone = !list.contains(squad, true);
        if(intel == null || gone || plan.targets.isEmpty()){
            //всё разгромлено или налётчиков не осталось
            if(intel != null) judge(plan, gone);
            end(plan, now + pause());
        }else if(now - plan.since >= plan.timeout
            || squad.state == Squad.State.retreat || squad.state == Squad.State.charge){
            //не получилось: пусть следующий налёт ищет другое место
            shun(intel, plan.team, plan.air, plan.cell, now + RaidRules.rejectTicks);
            judge(plan, true);
            end(plan, now + pause());
        }
    }

    /**
     * Хоть что-то разрушили - налёт удался. Ничего, да ещё сами пропали, отступили или не успели, - нет.
     * А если цели просто перестали быть целями (скажем, турель снова зарядили), судить не о чем.
     *
     * @param beaten налётчиков отогнали, перебили или им не хватило времени
     */
    private void judge(Plan plan, boolean beaten){
        if(plan.destroyed > 0 || beaten) brain.director.report(Maneuver.raid, plan.destroyed > 0);
    }

    /** Сколько после налёта ждать следующего: в настроении налётов - меньше. */
    private float pause(){
        return RaidRules.cooldownTicks * brain.director.mood().raidCooldown;
    }

    /** Разрушена постройка: если это цель идущего налёта, он уже не зря. */
    void buildingLost(Building build){
        for(int i = 0; i < plans.size; i++){
            Plan plan = plans.get(i);
            if(plan.active && build.team != plan.team && plan.targets.contains(build.pos())) plan.destroyed++;
        }
    }

    private void reject(Intel intel, Plan plan, float now){
        shun(intel, plan.team, plan.air, plan.cell, now + RaidRules.rejectTicks);
        end(plan, now + RaidRules.retryTicks);
    }

    private void shun(Intel intel, Team team, boolean air, int cell, float until){
        intel.raids.shun(rejectedBy(team, air), cell, until);
    }

    private IntFloatMap rejectedBy(Team team, boolean air){
        IntFloatMap map = rejected.get(key(team, air));
        if(map == null) rejected.put(key(team, air), map = new IntFloatMap());
        return map;
    }

    private void end(Plan plan, float again){
        drop(plan);
        plans.remove(plan, true);
        readyAt.put(key(plan.team, plan.air), again);
    }

    private static void drop(Plan plan){
        if(plan.squad.role == Squad.Role.raid) plan.squad.role = Squad.Role.none;
        plan.active = false;
    }

    private @Nullable Plan planFor(Team team, boolean air){
        for(int i = 0; i < plans.size; i++){
            Plan plan = plans.get(i);
            if(plan.team == team && plan.air == air) return plan;
        }
        return null;
    }

    /** Идущий налёт этого юнита или null. */
    private @Nullable Plan planOf(SquadMember owner, Unit unit){
        if(plans.isEmpty()) return null;
        Member m = owner.member();
        Squad squad = m.squad;
        if(squad == null || m.unit != unit || squad.role != Squad.Role.raid || !brain.uses(Tactic.sabotage)) return null;
        for(int i = 0; i < plans.size; i++){
            Plan plan = plans.get(i);
            if(plan.active && plan.squad == squad) return plan;
        }
        return null;
    }

    /** Идёт ли юнит прямо сейчас в налёт. */
    public boolean raiding(SquadMember owner, Unit unit){
        return planOf(owner, unit) != null;
    }

    /** Дорога к целям налёта для этого юнита или null, если он идёт обычной. */
    public @Nullable Routes.Slot slot(SquadMember owner, Unit unit, int costType, int toughness){
        Plan plan = planOf(owner, unit);
        if(plan == null || plan.air != unit.type.flying || (!plan.air && plan.costType != costType)) return null;
        return request(plan, toughness, Arms.breaker(unit));
    }

    /**
     * Ближайшая цель налёта, до края которой от юнита не дальше reach; прежняя, пока достаётся,
     * не меняется. Для тех, кто не в налёте, - null.
     */
    public @Nullable Building target(SquadMember owner, Unit unit, float reach, @Nullable Building current){
        Plan plan = planOf(owner, unit);
        return plan == null ? null : nearest(plan.targets, plan.blocks, unit, reach, current);
    }

    /**
     * То же по списку целей: позиции построек и какой там был блок. Нужно и налётам, и высаженным
     * прицельным десантом.
     */
    public static @Nullable Building nearest(IntSeq targets, IntSeq blocks, Unit unit, float reach,
                                             @Nullable Building current){
        Building best = null;
        float bestDistance = Float.MAX_VALUE;
        //цели из списка уходят не сразу после разрушения, поэтому каждую проверяем заново
        for(int i = 0; i < targets.size; i++){
            Building build = world.build(targets.get(i));
            if(build == null || build.team == unit.team || build.team == Team.derelict
                || build.block.id != blocks.get(i)) continue;
            float distance = unit.dst(build) - build.block.size * tilesize / 2f;
            if(distance > reach) continue;
            if(build == current) return build;
            if(distance < bestDistance){
                bestDistance = distance;
                best = build;
            }
        }
        return best;
    }

    private static float distance(Squad squad, float x, float y){
        float dx = squad.x - x, dy = squad.y - y;
        return (float)Math.sqrt(dx * dx + dy * dy);
    }

    /** До ближайшего ядра противника; если ядер нет, сравнивать не с чем. */
    private static float coreDistance(Squad squad){
        Seq<Building> cores = indexer.getEnemy(squad.team, BlockFlag.core);
        float best = Float.MAX_VALUE;
        for(int i = 0; i < cores.size; i++){
            best = Math.min(best, distance(squad, cores.get(i).x, cores.get(i).y));
        }
        return best;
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
}
