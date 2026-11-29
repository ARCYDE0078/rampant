package rampant.squad;

import arc.*;
import arc.struct.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;

import java.util.*;

import static mindustry.Vars.*;

/**
 * Приманки: следит за турелями с редким тяжёлым залпом и решает, кому из крепких переждать у края их
 * досягаемости, пока залп оттянут на себя дешёвые. Кто куда идёт, разведка видит раз в обход отрядов,
 * а готова ли турель, читается с самой постройки на каждом шаге: окно после выстрела короткое.
 */
public final class Baits{
    private final Brain brain;
    private final Seq<Post> posts = new Seq<>(false);
    private final Seq<Post> pool = new Seq<>(false);

    /** Турель, перед которой есть смысл ждать, - глазами одной команды ИИ. */
    private static final class Post{
        Team team;
        Turret.TurretBuild turret;
        float x, y, range, volley;
        boolean air;
        /** Самые дешёвые из тех, кто под этой турелью или на подходе к ней. */
        final float[] smallest = new float[BaitRules.minBaits];
    }

    Baits(Brain brain){
        this.brain = brain;
    }

    void reset(){
        pool.addAll(posts);
        posts.clear();
    }

    /** Раз в обход отрядов: какие турели тяжёлые и кто из дешёвых идёт на каждую. */
    void update(){
        reset();
        if(!brain.uses(Tactic.bait)) return;
        boolean recon = Core.settings.getBool(Brain.setRecon, false);
        for(int i = 0; i < brain.intels.size; i++){
            Intel intel = brain.intels.get(i);
            for(int t = 0; t < intel.turrets.size; t++){
                TurretInfo info = intel.turrets.get(t);
                if(!(info.heavy > 0f) || !(info.dpsGround > 0f) || (recon && !info.seen)
                    || !(world.build(info.pos) instanceof Turret.TurretBuild turret)) continue;
                Post post = pool.size > 0 ? pool.pop() : new Post();
                post.team = intel.team;
                post.turret = turret;
                post.x = info.x;
                post.y = info.y;
                post.range = info.range;
                post.volley = info.heavy;
                post.air = info.dpsAir > 0f;
                Arrays.fill(post.smallest, Float.MAX_VALUE);
                posts.add(post);
            }
        }
        if(posts.isEmpty()) return;

        var units = Groups.unit;
        for(int i = 0; i < units.size(); i++){
            Unit unit = units.index(i);
            if(unit.dead) continue;
            boolean grounded = unit.isGrounded();
            for(int p = 0; p < posts.size; p++){
                Post post = posts.get(p);
                if(post.team != unit.team || (!grounded && !post.air)) continue;
                if(unit.within(post.x, post.y, post.range + unit.hitSize / 2f + BaitRules.drawMargin)){
                    BaitRules.keepSmallest(post.smallest, unit.maxHealth);
                }
            }
        }
    }

    /** Сколько турелей с тяжёлым залпом сейчас на примете. */
    public int posts(){
        return posts.size;
    }

    /**
     * Стоять ли этому наземному юниту, не заходя под тяжёлую турель. Спрашивается на каждом шаге по
     * дороге; field, tile и next - его маршрут, клетка под ним и следующая.
     */
    boolean hold(Member m, Unit unit, RouteField field, Tile tile, Tile next, float now, float delta){
        if(posts.isEmpty() || !brain.uses(Tactic.bait)) return false;
        Squad squad = m.squad;
        //приманке положено лезть вперёд, налётчику - не отвлекаться, саппорт ходит за опекаемым
        if(squad == null || m.unit != unit || m.anchor() != null || m.tease != null
            || squad.role == Squad.Role.decoy || squad.role == Squad.Role.raid
            || (squad.state != Squad.State.march && squad.state != Squad.State.assault)) return false;

        boolean wait = false;
        for(int i = 0; i < posts.size && !wait; i++){
            Post post = posts.get(i);
            if(post.team != unit.team) continue;
            float reach = post.range + unit.hitSize / 2f;
            wait = BaitRules.waitingSpot(unit.dst(post.x, post.y), reach)
                && BaitRules.worth(post.volley, unit.maxHealth)
                && BaitRules.cheap(post.smallest[BaitRules.minBaits - 1], unit.maxHealth)
                && post.turret.isValid()
                && BaitRules.loaded(post.turret.reloadCounter, ((Turret)post.turret.block).reload)
                && entersSoon(field, tile, post, reach);
        }
        //в тесноте крепкий запер бы тех самых дешёвых, которых ждёт, а под чужим огнём стоять незачем
        if(!wait || !roomToPass(unit, tile, next) || underFire(unit)) return false;

        float waited = BaitRules.spent(m.baitWaited, now - m.baitAt);
        if(waited >= BaitRules.maxWait) return false;
        m.baitWaited = waited + delta;
        m.baitAt = now;
        return true;
    }

    private static boolean entersSoon(RouteField field, Tile tile, Post post, float reach){
        int width = field.width;
        int node = tile.x + tile.y * width;
        for(int i = 0; i < BaitRules.lookAhead; i++){
            int next = field.next(node % width, node / width);
            if(next < 0 || next == node) return false;
            node = next;
            float dx = (node % width) * tilesize - post.x, dy = (node / width) * tilesize - post.y;
            if(dx * dx + dy * dy <= reach * reach) return true;
        }
        return false;
    }

    /** Можно ли обойти стоящего хотя бы с одной стороны. */
    private static boolean roomToPass(Unit unit, Tile tile, Tile next){
        int dx = Integer.signum(next.x - tile.x), dy = Integer.signum(next.y - tile.y);
        if(dx == 0 && dy == 0) return true;
        int need = (int)Math.ceil(unit.hitSize / tilesize) + 1;
        return open(unit, tile, -dy, dx, need) || open(unit, tile, dy, -dx, need);
    }

    private static boolean open(Unit unit, Tile tile, int stepX, int stepY, int count){
        for(int i = 1; i <= count; i++){
            if(!unit.canPass(tile.x + stepX * i, tile.y + stepY * i)) return false;
        }
        return true;
    }

    /** Достаёт ли до юнита прямо здесь хоть одна стреляющая турель. */
    private boolean underFire(Unit unit){
        Intel intel = brain.intel(unit.team);
        if(intel == null) return false;
        for(int i = 0; i < intel.turrets.size; i++){
            TurretInfo t = intel.turrets.get(i);
            if(!(t.dpsGround > 0f)) continue;
            float dx = unit.x - t.x, dy = unit.y - t.y, reach = t.range + unit.hitSize / 2f;
            float distance2 = dx * dx + dy * dy;
            if(distance2 <= reach * reach && distance2 >= t.minRange * t.minRange) return true;
        }
        return false;
    }
}
