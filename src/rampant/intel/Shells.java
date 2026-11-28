package rampant.intel;

import arc.func.*;
import arc.struct.*;
import arc.util.*;
import mindustry.entities.bullet.*;
import mindustry.gen.*;
import rampant.logic.*;

/**
 * Летящие снаряды артиллерии: куда и когда каждый упадёт. Один список на всех - чтобы каждый юнит
 * не перебирал все пули на карте.
 */
public class Shells{
    private static final float refreshTicks = 4f;

    public static final class Shell{
        public int team;
        /** Место падения, радиус взрыва и скорость снаряда (по ней видно, откуда летит). */
        public float x, y, radius, vx, vy;
        /** Когда упадёт, в тиках по {@link Time#time}. */
        public float lands;
        /** Только что выпущен: уклонение таких ещё не замечает. */
        public boolean fresh;
        /** Взрыв не достаёт летящих. */
        public boolean groundOnly;
    }

    /** Записи переиспользуются: в силе только первые count. */
    private final Seq<Shell> pool = new Seq<>();
    private int count;
    private float timer;
    private final Cons<Bullet> collect = this::collect;

    public int size(){
        return count;
    }

    public Shell get(int i){
        return pool.get(i);
    }

    public void clear(){
        count = 0;
        timer = 0f;
    }

    public void update(float delta){
        timer -= delta;
        if(timer > 0f) return;
        timer = refreshTicks;
        count = 0;
        Groups.bullet.each(collect);
    }

    private void collect(Bullet bullet){
        if(!(bullet.type instanceof ArtilleryBulletType type) || !type.collidesGround
            || !(type.splashDamage > 0f) || !(type.splashDamageRadius > 0f)) return;
        float left = bullet.lifetime - bullet.time;
        if(!(left > 0f)) return;

        if(count == pool.size) pool.add(new Shell());
        Shell shell = pool.get(count++);
        float travel = DodgeRules.travel(left, type.drag);
        shell.team = bullet.team.id;
        shell.x = bullet.x + bullet.vel.x * travel;
        shell.y = bullet.y + bullet.vel.y * travel;
        shell.vx = bullet.vel.x;
        shell.vy = bullet.vel.y;
        shell.radius = type.splashDamageRadius;
        shell.lands = Time.time + left;
        shell.fresh = bullet.time < DodgeRules.reaction;
        shell.groundOnly = !type.collidesAir;
    }
}
