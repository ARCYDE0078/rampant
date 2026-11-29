package rampant.squad;

import arc.*;
import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.entities.*;
import mindustry.entities.units.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.units.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.util.*;

import static mindustry.Vars.*;

/**
 * Осада турелей с воздуха: каждому дальнобойному летуну - своя огневая точка вне досягаемости всех
 * зениток и не вплотную к соседям, а части воздушных второго и третьего уровня - тот, кого прикрывать.
 * Здесь решается только кто, куда и при ком; водит их ИИ.
 * <p>
 * Правила - в {@link PerimeterRules}.
 */
public final class Perimeter{
    /** Огневая точка: какую турель бить и откуда. */
    public static final class Post{
        public int pos;
        public float x, y;
    }

    /** Кого прикрывает эскорт и какое место возле него занимает. */
    public static final class Escort{
        public final Unit ward;
        int slot;

        Escort(Unit ward){
            this.ward = ward;
        }
    }

    /** То, что осада помнит о своём летуне; живёт в его ИИ. */
    public static final class Siege{
        @Nullable Post post;
        /** Турели, по которым долго били без толку: позиция - до какого времени не трогать. */
        private final IntFloatMap banned = new IntFloatMap();
        private float bestHealth, futile, retryAt;

        public @Nullable Post post(){
            return post;
        }
    }

    /** ИИ летуна, которого можно поставить на огневую точку. */
    public interface Besieger{
        Siege siege();

        /** Свободен ли для осады: начатый рейс с пассажирами сперва доводят до конца. */
        boolean canBesiege();
    }

    /** Запас от чужих зениток при выборе точки; уже занятую бросают, только оказавшись под огнём. */
    private static final float clearance = 16f;
    /** Турель, не бьющая по воздуху, подождёт: сперва снимают зенитки. */
    private static final float harmlessPenalty = 120f;
    /** Точка, до которой напрямик не долететь мимо зениток, хуже заметно более дальней. */
    private static final float crossPenalty = 600f;
    private static final float crossSample = 24f;
    /** Так близко к своей точке считается, что летун уже на ней и бьёт. */
    private static final float onPost = 32f;
    /** Если встать некуда, заново искать не раньше, чем через столько тиков. */
    private static final float retryTicks = 60f;
    private static final int maxSlots = 63;
    /** Дальше стольких подходящих турелей свободного места не ищем: на огромной базе это дорого. */
    private static final int maxTargets = 64;

    private final Brain brain;
    private final Seq<Unit> besiegers = new Seq<>(), claimed = new Seq<>(), wards = new Seq<>();
    private final Seq<Member> flyers = new Seq<>(), pool = new Seq<>(), escorts = new Seq<>();
    private final Seq<TurretInfo> targets = new Seq<>();
    private final ObjectIntMap<UnitType> tiers = new ObjectIntMap<>();
    private final ObjectIntMap<Unit> load = new ObjectIntMap<>();
    private final ObjectMap<Unit, long[]> taken = new ObjectMap<>();
    private boolean tiersBuilt;
    private float last;
    private int posted;

    Perimeter(Brain brain){
        this.brain = brain;
    }

    /** Отпускает всех: новая карта или тактика закрылась. */
    void reset(){
        release();
        tiers.clear();
        tiersBuilt = false;
        last = 0f;
    }

    private void release(){
        for(int i = 0; i < besiegers.size; i++){
            if(besiegers.get(i).controller() instanceof Besieger b) b.siege().post = null;
        }
        for(int i = 0; i < escorts.size; i++) escorts.get(i).escort = null;
        besiegers.clear();
        claimed.clear();
        escorts.clear();
        flyers.clear();
        posted = 0;
    }

    /** Сколько летунов сейчас стоят на огневых точках или летят на них. */
    public int besieging(){
        return posted;
    }

    /** Сколько летунов сейчас в эскорте. */
    public int escorting(){
        return escorts.size;
    }

    /** Раз в обход отрядов. */
    void update(Squads squads, float now){
        float delta = last > 0f ? Math.max(0f, now - last) : 0f;
        last = now;
        if(!brain.uses(Tactic.perimeter)){
            if(besiegers.size > 0 || escorts.size > 0) release();
            return;
        }
        gather();
        posted = 0;
        claimed.clear();
        assignPosts(now, delta);
        assignEscorts(squads);
    }

    private void gather(){
        besiegers.clear();
        flyers.clear();
        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            if(unit.dead || !unit.type.flying || !Brain.isAiTeam(unit.team)) continue;
            UnitController controller = unit.controller();
            if(controller instanceof Besieger b){
                if(b.canBesiege() && PerimeterRules.standoff(reach(unit.type))) besiegers.add(unit);
                else b.siege().post = null;
            }else if(controller instanceof SquadMember owner){
                Member m = owner.member();
                m.unit = unit;
                if(m.hunt == null && owner.canEscort() && escortable(unit.type)) flyers.add(m);
                else m.escort = null;
            }
        }
        //погибших и выбывших из строя эскортов забываем: счёт ведём по живым
        for(int i = escorts.size - 1; i >= 0; i--){
            Member m = escorts.get(i);
            if(m.escort == null || !flyers.contains(m, true)){
                m.escort = null;
                escorts.remove(i);
            }
        }
    }

    /** Докуда летун достаёт постройку, повернувшись к ней носом; 0 - по земле стрелять нечем. */
    public static float reach(UnitType type){
        float best = 0f;
        var weapons = type.weapons;
        for(int i = 0; i < weapons.size; i++){
            Weapon weapon = weapons.get(i);
            if(Arms.hitsGround(weapon)) best = Math.max(best, weapon.range() - Math.max(0f, -weapon.y));
        }
        return best;
    }

    private void assignPosts(float now, float delta){
        boolean recon = Core.settings.getBool(Brain.setRecon, false);
        //сперва те, у кого точка уже есть и годится: новички расходятся вокруг них
        for(int i = 0; i < besiegers.size; i++){
            Unit unit = besiegers.get(i);
            Siege siege = ((Besieger)unit.controller()).siege();
            if(siege.post == null) continue;
            Intel intel = brain.intel(unit.team);
            if(intel != null && keep(intel, unit, siege, now, delta, recon)) claimed.add(unit);
            else siege.post = null;
        }
        for(int i = 0; i < besiegers.size; i++){
            Unit unit = besiegers.get(i);
            Siege siege = ((Besieger)unit.controller()).siege();
            if(siege.post != null || now < siege.retryAt) continue;
            Intel intel = brain.intel(unit.team);
            Post post = intel == null ? null : choose(intel, unit, siege, now, recon);
            if(post == null){
                siege.retryAt = now + retryTicks;
                continue;
            }
            siege.post = post;
            siege.futile = 0f;
            siege.bestHealth = Float.MAX_VALUE;
            claimed.add(unit);
        }
        posted = claimed.size;
    }

    private @Nullable Building turretAt(Unit unit, int pos){
        Building build = world.build(pos);
        return build instanceof BaseTurret.BaseTurretBuild && build.isValid() && build.team != unit.team
            && build.team != Team.derelict ? build : null;
    }

    private static @Nullable TurretInfo find(Intel intel, int pos){
        for(int i = 0; i < intel.turrets.size; i++){
            if(intel.turrets.get(i).pos == pos) return intel.turrets.get(i);
        }
        return null;
    }

    /** Годится ли занятая точка по-прежнему. */
    private boolean keep(Intel intel, Unit unit, Siege siege, float now, float delta, boolean recon){
        Post post = siege.post;
        TurretInfo info = find(intel, post.pos);
        Building build = turretAt(unit, post.pos);
        if(info == null || build == null || (recon && !info.seen)) return false;
        if(Mathf.dst(post.x, post.y, info.x, info.y) > KiteRules.outer(reach(unit.type), build.block.size * tilesize)){
            return false;
        }
        if(covered(intel, unit.hitSize, post.x, post.y, recon, null, 0f)) return false;

        //стоит и бьёт, а турель цела: прикрыта куполом или снаряды сбивают - эту оставляем в покое
        if(!unit.within(post.x, post.y, onPost)) return true;
        if(build.health < siege.bestHealth - 0.5f){
            siege.bestHealth = build.health;
            siege.futile = 0f;
            return true;
        }
        siege.futile += delta;
        if(siege.futile < KiteRules.futileTicks) return true;
        siege.banned.put(post.pos, now + KiteRules.banTicks);
        return false;
    }

    /**
     * Ближайшая годная точка: на кольце вокруг турели, вне всех зениток и поодаль от соседей. Если всё
     * кольцо занято, встаёт туда, где просторнее всего.
     */
    private @Nullable Post choose(Intel intel, Unit unit, Siege siege, float now, boolean recon){
        float reach = reach(unit.type);
        targets.clear();
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo info = intel.turrets.get(i);
            if(!recon || info.seen) targets.add(info);
        }
        targets.sort(t -> unit.dst2(t.x, t.y));

        float best = Float.MAX_VALUE, bestX = 0f, bestY = 0f;
        float room = -Float.MAX_VALUE, tightScore = Float.MAX_VALUE, tightX = 0f, tightY = 0f;
        int chosen = -1, tight = -1, tried = 0;
        for(int i = 0; i < targets.size; i++){
            TurretInfo info = targets.get(i);
            //дальше пойдут только точки хуже уже найденной
            if(chosen >= 0 && unit.dst(info.x, info.y) - reach - 5f * tilesize > best) break;
            Building build = turretAt(unit, info.pos);
            if(build == null || siege.banned.get(info.pos, 0f) > now) continue;
            float size = build.block.size * tilesize;
            if(info.antiAir && !KiteRules.canSnipe(reach, info.range, unit.hitSize, size)) continue;
            if(++tried > maxTargets) break;
            float stand = info.antiAir ? KiteRules.stand(reach, reach, info.range, unit.hitSize, size)
                : PerimeterRules.harmlessStand(reach, size);
            float base = Angles.angle(info.x, info.y, unit.x, unit.y);

            for(int a = 0; a < PerimeterRules.angles; a++){
                float angle = base + PerimeterRules.offset(a);
                float x = info.x + Angles.trnsx(angle, stand), y = info.y + Angles.trnsy(angle, stand);
                if(x < 0f || y < 0f || x > world.unitWidth() || y > world.unitHeight()) continue;
                //от самой цели запас уже заложен в расстояние, от остальных берём побольше
                if(covered(intel, unit.hitSize, x, y, recon, info, clearance)) continue;

                float free = room(unit, x, y);
                float score = unit.dst(x, y) + (info.antiAir ? 0f : harmlessPenalty);
                if(free >= 0f){
                    if(score >= best) continue;
                    if(crosses(intel, unit, x, y, recon)) score += crossPenalty;
                    if(score >= best) continue;
                    best = score;
                    bestX = x;
                    bestY = y;
                    chosen = info.pos;
                }else if(free > room + 1f || (free > room - 1f && score < tightScore)){
                    room = free;
                    tightScore = score;
                    tightX = x;
                    tightY = y;
                    tight = info.pos;
                }
            }
        }

        if(chosen < 0 && tight < 0) return null;
        Post post = new Post();
        post.pos = chosen >= 0 ? chosen : tight;
        post.x = chosen >= 0 ? bestX : tightX;
        post.y = chosen >= 0 ? bestY : tightY;
        return post;
    }

    /** Насколько точка дальше положенного от ближайшей занятой; отрицательное - тесно. */
    private float room(Unit unit, float x, float y){
        float least = Float.MAX_VALUE;
        for(int i = 0; i < claimed.size; i++){
            Unit other = claimed.get(i);
            if(other == unit || other.team != unit.team) continue;
            Post post = ((Besieger)other.controller()).siege().post;
            if(post == null) continue;
            least = Math.min(least, Mathf.dst(x, y, post.x, post.y)
                - PerimeterRules.spacing(unit.hitSize, other.hitSize));
        }
        return least;
    }

    private boolean crosses(Intel intel, Unit unit, float x, float y, boolean recon){
        float dx = x - unit.x, dy = y - unit.y;
        int steps = Math.max(1, (int)(Math.sqrt(dx * dx + dy * dy) / crossSample));
        for(int i = 1; i <= steps; i++){
            if(covered(intel, unit.hitSize, unit.x + dx * i / steps, unit.y + dy * i / steps, recon, null, 0f)){
                return true;
            }
        }
        return false;
    }

    /**
     * Достаёт ли в эту точку хоть одна зенитка. Молчащая без патронов тоже считается: подвезут их в
     * любой миг, а точки при перебоях с подачей не должны скакать.
     *
     * @param exact турель, от которой запас не нужен, или null
     */
    private static boolean covered(Intel intel, float hitSize, float x, float y, boolean recon,
                                   @Nullable TurretInfo exact, float extra){
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo t = intel.turrets.get(i);
            if(!t.antiAir || (recon && !t.seen)) continue;
            float radius = KiteRules.danger(t.range, hitSize) + (t == exact ? 0f : extra);
            float dx = x - t.x, dy = y - t.y;
            if(dx * dx + dy * dy < radius * radius) return true;
        }
        return false;
    }

    /** Под огнём ли зениток такой летун в этой точке. */
    public boolean covered(Unit unit, float x, float y){
        Intel intel = brain.intel(unit.team);
        return intel != null && covered(intel, unit.hitSize, x, y, Core.settings.getBool(Brain.setRecon, false),
            null, 0f);
    }

    /**
     * Куда выбираться из-под зениток.
     *
     * @return false - юнит и так не под ними; иначе в out - направление прочь
     */
    public boolean wayOut(Unit unit, Vec2 out){
        out.setZero();
        Intel intel = brain.intel(unit.team);
        if(intel == null) return false;
        boolean recon = Core.settings.getBool(Brain.setRecon, false), under = false;
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo t = intel.turrets.get(i);
            if(!t.antiAir || (recon && !t.seen)) continue;
            float radius = KiteRules.danger(t.range, unit.hitSize);
            float dx = unit.x - t.x, dy = unit.y - t.y, distance = Mathf.len(dx, dy);
            if(distance >= radius || distance < 0.01f) continue;
            //чем глубже в чьём-то радиусе, тем сильнее тянет прочь именно от него
            float pull = (radius - distance + tilesize) / distance;
            out.add(dx * pull, dy * pull);
            under = true;
        }
        return under;
    }

    // ---- эскорт ----

    /** Годится ли тип в эскорт: вооружённый летун второго или третьего уровня. */
    public boolean escortable(UnitType type){
        return type.flying && !type.weapons.isEmpty() && PerimeterRules.escortTier(tier(type));
    }

    /**
     * Уровень юнита по рецептам самой игры: что выпускает завод - первый, что получает из него
     * преобразователь - второй и так далее; 0 - так не делается.
     */
    public int tier(UnitType type){
        if(!tiersBuilt) buildTiers();
        return tiers.get(type, 0);
    }

    private void buildTiers(){
        tiersBuilt = true;
        tiers.clear();
        for(Block block : content.blocks()){
            if(block instanceof UnitFactory factory){
                for(var plan : factory.plans) tiers.put(plan.unit, 1);
            }
        }
        //уровней в игре пять; лишние проходы ничего не меняют
        for(int pass = 0; pass < 6; pass++){
            for(Block block : content.blocks()){
                if(!(block instanceof Reconstructor reconstructor)) continue;
                for(UnitType[] upgrade : reconstructor.upgrades){
                    int from = tiers.get(upgrade[0], 0);
                    if(from > 0 && tiers.get(upgrade[1], 0) == 0) tiers.put(upgrade[1], from + 1);
                }
            }
        }
    }

    private void assignEscorts(Squads squads){
        for(int i = 0; i < brain.intels.size; i++) assignEscorts(squads, brain.intels.get(i).team);
        escorts.clear();
        for(int i = 0; i < flyers.size; i++){
            if(flyers.get(i).escort != null) escorts.add(flyers.get(i));
        }
    }

    private void assignEscorts(Squads squads, Team team){
        wards.clear();
        for(int i = 0; i < claimed.size; i++){
            if(claimed.get(i).team == team) wards.add(claimed.get(i));
        }
        pool.clear();
        for(int i = 0; i < flyers.size; i++){
            if(flyers.get(i).unit.team == team) pool.add(flyers.get(i));
        }
        if(wards.isEmpty()){
            for(int i = 0; i < pool.size; i++) pool.get(i).escort = null;
            return;
        }

        int want = PerimeterRules.escorts(pool.size), share = (want + wards.size - 1) / wards.size;
        //уже приставленные - первыми, дальше те, кто может отгонять чужую авиацию, из них ближние
        pool.sort(m -> (m.escort != null ? -2e6f : 0f) + (m.unit.type.targetAir ? 0f : 1e6f) + nearest(m.unit));

        load.clear();
        taken.clear();
        int picked = 0;
        for(int i = 0; i < pool.size; i++){
            Member m = pool.get(i);
            Escort escort = m.escort;
            if(picked < want && escort != null && wards.contains(escort.ward, true)
                && load.get(escort.ward, 0) < share && claim(escort.ward, escort.slot)){
                load.increment(escort.ward, 1);
                picked++;
            }else{
                m.escort = null;
            }
        }
        for(int i = 0; i < pool.size && picked < want; i++){
            Member m = pool.get(i);
            if(m.escort != null) continue;
            Unit ward = null;
            for(int w = 0; w < wards.size; w++){
                Unit other = wards.get(w);
                if(ward == null || load.get(other, 0) < load.get(ward, 0)
                    || (load.get(other, 0) == load.get(ward, 0) && m.unit.dst2(other) < m.unit.dst2(ward))){
                    ward = other;
                }
            }
            Escort escort = new Escort(ward);
            while(!claim(ward, escort.slot) && escort.slot < maxSlots) escort.slot++;
            load.increment(ward, 1);
            //из отряда он уходит: у эскорта свои дела
            squads.leave(m);
            m.escort = escort;
            picked++;
        }
    }

    private float nearest(Unit unit){
        float best = Float.MAX_VALUE;
        for(int i = 0; i < wards.size; i++) best = Math.min(best, unit.dst(wards.get(i)));
        return best;
    }

    private boolean claim(Unit ward, int slot){
        long[] bits = taken.get(ward, () -> new long[1]);
        long bit = 1L << Math.min(slot, maxSlots);
        if((bits[0] & bit) != 0L) return false;
        bits[0] |= bit;
        return true;
    }

    // ---- что делать ИИ прямо сейчас ----

    /** Огневая точка этого летуна, если ему сейчас осаждать, или null. */
    public @Nullable Post post(Besieger owner, Unit unit){
        Siege siege = owner.siege();
        return siege.post != null && brain.uses(Tactic.perimeter) && turretAt(unit, siege.post.pos) != null
            ? siege.post : null;
    }

    /** Кого этот летун прикрывает, или null. */
    public @Nullable Escort escort(SquadMember owner, Unit unit){
        Member m = owner.member();
        Escort escort = m.escort;
        return escort != null && m.unit == unit && brain.uses(Tactic.perimeter) && escort.ward.isAdded()
            && !escort.ward.dead && escort.ward.team == unit.team ? escort : null;
    }

    /** Место эскорта: с дальней от турели стороны опекаемого, а если там зенитки - сбоку. */
    public Vec2 station(Escort escort, Unit unit, Vec2 out){
        Unit ward = escort.ward;
        Post post = ward.controller() instanceof Besieger b ? b.siege().post : null;
        Building turret = post == null ? null : world.build(post.pos);
        float away = turret != null ? turret.angleTo(ward) : ward.rotation + 180f;
        float distance = PerimeterRules.escortDistance(ward.hitSize, unit.hitSize, escort.slot);
        //своё место, а потом соседние по очереди
        for(int i = 0; i < 5; i++){
            out.trns(away + PerimeterRules.flank(escort.slot + i), distance).add(ward);
            if(!covered(unit, out.x, out.y)) return out;
        }
        return out.set(ward.x, ward.y);
    }

    /**
     * Противник возле опекаемого, которого эскорт может достать, не залетая под зенитки: ближайший к
     * опекаемому, или null.
     */
    public @Nullable Unit threat(Unit unit, Unit ward){
        return Units.closestEnemy(unit.team, ward.x, ward.y, PerimeterRules.leash, foe -> {
            if(foe instanceof BlockUnitc || !foe.checkTarget(unit.type.targetAir, unit.type.targetGround)){
                return false;
            }
            //бить будет с расстояния выстрела со своей стороны - там и не должно быть зениток
            float range = unit.range() * 0.8f, distance = unit.dst(foe);
            if(distance <= range) return true;
            float x = foe.x + (unit.x - foe.x) / distance * range, y = foe.y + (unit.y - foe.y) / distance * range;
            return !covered(unit, x, y);
        });
    }
}
