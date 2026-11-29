package rampant.squad;

import arc.*;
import arc.math.*;
import arc.struct.*;
import arc.util.*;
import mindustry.core.*;
import mindustry.gen.*;
import mindustry.type.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/**
 * Дразнилки: несколько самых вёртких из отряда заходят под турель, от чьих выстрелов могут уйти, и
 * ездят туда-сюда по дуге - она тратит залпы впустую, пока остальные делают своё дело. Здесь решается
 * только кто и под какую турель; водит их ИИ.
 */
public final class Teases{
    /** Куда поставлен дразнящий: дуга радиуса radius вокруг турели с серединой в направлении arc. */
    public static final class Post{
        public int pos;
        public float x, y, radius, arc;
    }

    /** Насколько дальше обычного можно отстать от турели, прежде чем бросить уже начатое. */
    private static final float keepMargin = 80f;
    /** Во сколько единиц урона в секунду обходится каждый градус в сторону от своего отряда. */
    private static final float turnPenalty = 0.4f;
    /** Двоим на одной дуге достался бы один взрыв на двоих. */
    private static final float crowdPenalty = 200f, crowdAngle = 50f;
    /** Чужая турель, от которой тоже можно увернуться, всё же мешает: развороты под двух не угадать. */
    private static final float crossShare = 0.5f;
    private static final float[] offsets = {0f, 30f, -30f, 60f, -60f, 90f, -90f};

    private final Brain brain;
    private final Seq<Member> dodgers = new Seq<>();
    private final Seq<Post> taken = new Seq<>();
    private final Seq<TurretInfo> targets = new Seq<>();
    /** Середина тех, кто идёт делом, - без самих дразнящих. */
    private float coreX, coreY;
    private int count;

    Teases(Brain brain){
        this.brain = brain;
    }

    void reset(){
        taken.clear();
        count = 0;
    }

    /** Сколько юнитов сейчас дразнят турели. */
    public int count(){
        return count;
    }

    /** Достаточно ли юнит такого типа вёрток, чтобы дразнить. */
    public static boolean nimble(UnitType type){
        //поворотом на ходу пришлось бы объезжать дугу, а не разворачиваться на месте
        return !type.flying && type.omniMovement && !type.weapons.isEmpty() && TeaseRules.dodger(type.speed, type.hitSize);
    }

    /** Раз в обход отрядов, после раздачи лекарей и опекаемых. */
    void update(Seq<Squad> squads){
        reset();
        boolean on = brain.uses(Tactic.tease);
        for(int i = 0; i < squads.size; i++) assign(squads.get(i), on);
    }

    private static boolean busy(Squad squad){
        return (squad.state != Squad.State.march && squad.state != Squad.State.gather
            && squad.state != Squad.State.assault)
            || (squad.role != Squad.Role.none && squad.role != Squad.Role.flank);
    }

    private void assign(Squad squad, boolean on){
        dodgers.clear();
        Intel intel = brain.intel(squad.team);
        boolean fit = on && intel != null && !squad.flying() && !busy(squad)
            && squad.members.size >= TeaseRules.minSquad;
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            if(fit && m.anchor() == null && m.medic == null && m.patient == null && m.owner.canTease()
                && m.present() && nimble(m.unit.type)){
                dodgers.add(m);
            }else{
                m.tease = null;
            }
        }
        if(dodgers.isEmpty()) return;

        measureCore(squad);
        //уже дразнящие - первыми, дальше самые целые
        dodgers.sort(m -> (m.tease != null ? -2f : 0f) - m.unit.health / m.unit.maxHealth);
        int want = TeaseRules.count(dodgers.size), picked = 0;
        for(int i = 0; i < dodgers.size; i++){
            Member m = dodgers.get(i);
            boolean already = m.tease != null;
            if(picked >= want || !TeaseRules.healthy(m.unit.health / m.unit.maxHealth, already)){
                m.tease = null;
                continue;
            }
            if(!already || !keep(intel, m, m.tease)) m.tease = choose(intel, m);
            if(m.tease != null){
                taken.add(m.tease);
                picked++;
                count++;
            }
        }
    }

    private void measureCore(Squad squad){
        float x = 0f, y = 0f;
        int others = 0;
        for(int i = 0; i < squad.members.size; i++){
            Member m = squad.members.get(i);
            if(m.tease != null) continue;
            x += m.unit.x;
            y += m.unit.y;
            others++;
        }
        coreX = others == 0 ? squad.x : x / others;
        coreY = others == 0 ? squad.y : y / others;
    }

    /** Годится ли турель вообще: стреляет по земле, есть чем и разведка о ней знает. */
    private static boolean armed(TurretInfo t, boolean recon){
        return t.dpsGround > 0f && !t.starving && (!recon || t.seen);
    }

    /** Насколько дальше своей досягаемости турель от отряда. */
    private float gap(TurretInfo t){
        return Mathf.dst(coreX, coreY, t.x, t.y) - t.range;
    }

    /** На каком расстоянии от турели ездить: на дальнем краю, но ближе к ней, чем свой отряд. */
    private float ring(TurretInfo t, Unit unit){
        float far = Math.min(t.range * TeaseRules.ringShare, Mathf.dst(coreX, coreY, t.x, t.y) - TeaseRules.ahead);
        float near = Math.max(t.minRange + unit.hitSize, t.range * 0.5f);
        return Math.min(Math.max(far, near), t.range + unit.hitSize / 2f - 6f);
    }

    /** Остаётся ли в силе прежнее место; заодно подтягивает радиус за отрядом. */
    private boolean keep(Intel intel, Member m, Post post){
        boolean recon = Core.settings.getBool(Brain.setRecon, false);
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo t = intel.turrets.get(i);
            if(t.pos != post.pos) continue;
            if(!armed(t, recon) || gap(t) > TeaseRules.approach + keepMargin) return false;
            float radius = ring(t, m.unit);
            Building build = world.build(t.pos);
            if(build == null || Evasion.flight(build, m.unit.type, radius) < 0f) return false;
            float px = post.x + Angles.trnsx(post.arc, radius), py = post.y + Angles.trnsy(post.arc, radius);
            if(!Mathf.within(px, py, coreX, coreY, TeaseRules.leash + keepMargin)) return false;
            if(!TeaseRules.bearable(unavoidable(intel, t, m.unit, px, py, recon), m.unit.health)) return false;
            post.radius = radius;
            return true;
        }
        return false;
    }

    private @Nullable Post choose(Intel intel, Member m){
        boolean recon = Core.settings.getBool(Brain.setRecon, false);
        targets.clear();
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo t = intel.turrets.get(i);
            if(armed(t, recon) && gap(t) <= TeaseRules.approach) targets.add(t);
        }
        //ближайшая; занятую другим дразнящим - только если больше некого
        targets.sort(t -> gap(t) + (drawn(t.pos) ? TeaseRules.approach * 2f : 0f));
        Unit unit = m.unit;
        for(int i = 0; i < targets.size; i++){
            TurretInfo t = targets.get(i);
            float radius = ring(t, unit);
            Building build = world.build(t.pos);
            if(build == null || Evasion.flight(build, unit.type, radius) < 0f) continue;

            float home = Mathf.angle(coreX - t.x, coreY - t.y), best = Float.MAX_VALUE, arc = 0f;
            for(float offset : offsets){
                float angle = home + offset;
                float x = t.x + Angles.trnsx(angle, radius), y = t.y + Angles.trnsy(angle, radius);
                int tx = World.toTile(x), ty = World.toTile(y);
                if(world.tile(tx, ty) == null || !unit.canPass(tx, ty)
                    || !Mathf.within(x, y, coreX, coreY, TeaseRules.leash)) continue;
                float fire = unavoidable(intel, t, unit, x, y, recon);
                if(!TeaseRules.bearable(fire, unit.health)) continue;
                float score = fire + Math.abs(offset) * turnPenalty + (crowded(t.pos, angle) ? crowdPenalty : 0f);
                if(score < best){
                    best = score;
                    arc = angle;
                }
            }
            if(best == Float.MAX_VALUE) continue;

            Post post = new Post();
            post.pos = t.pos;
            post.x = t.x;
            post.y = t.y;
            post.radius = radius;
            post.arc = arc;
            return post;
        }
        return null;
    }

    private boolean drawn(int pos){
        for(int i = 0; i < taken.size; i++){
            if(taken.get(i).pos == pos) return true;
        }
        return false;
    }

    private boolean crowded(int pos, float angle){
        for(int i = 0; i < taken.size; i++){
            Post other = taken.get(i);
            if(other.pos == pos && Angles.within(other.arc, angle, crowdAngle)) return true;
        }
        return false;
    }

    /** Урон в секунду, который достанется в этой точке кроме самой дразнимой турели. */
    private float unavoidable(Intel intel, TurretInfo except, Unit unit, float x, float y, boolean recon){
        float sum = 0f;
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo t = intel.turrets.get(i);
            if(t == except || !armed(t, recon)) continue;
            float distance = Mathf.dst(x, y, t.x, t.y);
            if(distance > t.range + unit.hitSize / 2f || distance < t.minRange) continue;
            Building build = world.build(t.pos);
            boolean evadable = build != null && Evasion.flight(build, unit.type, distance) >= 0f;
            sum += evadable ? t.dpsGround * crossShare : t.dpsGround;
        }
        return sum;
    }

    /** Место этого юнита, если ему сейчас дразнить, или null. */
    public @Nullable Post post(SquadMember owner, Unit unit){
        Member m = owner.member();
        Squad squad = m.squad;
        return squad != null && m.unit == unit && m.tease != null && !busy(squad) && brain.uses(Tactic.tease)
            ? m.tease : null;
    }
}
