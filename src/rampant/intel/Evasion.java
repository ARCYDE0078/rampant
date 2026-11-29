package rampant.intel;

import arc.util.*;
import mindustry.entities.bullet.*;
import mindustry.entities.pattern.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.logic.*;

/**
 * Можно ли увернуться от выстрела этой турели на этом юните: развернуться сразу после выстрела, а от
 * ракеты - рвануть в последний момент. Всё читается из турели, её нынешнего боеприпаса и типа юнита,
 * поэтому патчи карты и чужие турели считаются по тем же правилам.
 */
public final class Evasion{
    /** Очередь длиннее этого одним разворотом не обмануть: поздние снаряды целят уже по новому ходу. */
    private static final float maxBurst = 12f;
    /** Медленнее этого снаряды не оцениваем (лучи, молнии и мины стоят на месте). */
    private static final float minBulletSpeed = 0.5f;
    /** Ракета внутри ракеты - ещё можно, глубже не заглядываем. */
    private static final int spawnDepth = 2;

    private Evasion(){}

    /**
     * Сколько тиков летит выстрел этой турели с такого расстояния.
     *
     * @return -1 - от этого выстрела юнит этого типа не уйдёт (или стрелять турели нечем)
     */
    public static float flight(Building build, UnitType unit, float distance){
        BulletType ammo = ammo(build);
        if(ammo == null || ammo.intervalBullet != null) return -1f;
        Turret type = (Turret)build.block;
        Turret.TurretBuild turret = (Turret.TurretBuild)build;
        ShootPattern pattern = ammo.shootPattern != null ? ammo.shootPattern : type.shoot;
        if(pattern.shotDelay * (pattern.shots - 1) > maxBurst) return -1f;
        float period = TurretFire.period(turret, ammo);
        if(!(period < Float.POSITIVE_INFINITY)) return -1f;

        UnitType missile = ammo.spawnUnit;
        if(missile != null){
            if(period < TeaseRules.minReload) return -1f;
            if(jink(missile, unit) < 0f) return -1f;
            //разгоняется ракета не сразу
            return distance / Math.max(missile.speed, minBulletSpeed) + Math.max(0f, missile.missileAccelTime) * 0.66f;
        }

        if(!(ammo instanceof BasicBulletType) || !(ammo.speed >= minBulletSpeed)) return -1f;
        float ticks = distance / ammo.speed;
        float fan = pattern instanceof ShootSpread spread ? (spread.shots - 1) * spread.spread : 0f;
        float need = TeaseRules.need(splash(ammo, 0), unit.hitSize, ammo.hitSize, distance, fan);
        //берущую упреждение обманывает разворот; целящей прямо в юнит достаточно, что он не стоит
        float moved = leads(type, ammo)
            ? TeaseRules.swerve(unit.speed, unit.accel, unit.drag, ticks)
            : TeaseRules.cruise(unit.speed, unit.accel, unit.drag) * ticks;
        return TeaseRules.dodgeable(period, ammo.homingPower, moved, need) ? ticks : -1f;
    }

    /** Берёт ли турель упреждение: только такую и надо обманывать разворотом сразу после выстрела. */
    public static boolean leads(Building build){
        BulletType ammo = ammo(build);
        return ammo != null && ammo.spawnUnit == null && leads((Turret)build.block, ammo);
    }

    private static boolean leads(Turret type, BulletType ammo){
        return type.predictTarget && ammo.speed >= 0.01f;
    }

    /** За сколько тиков до удара пора рвануть от такой ракеты; -1 - не уйти. */
    public static float jink(UnitType missile, UnitType unit){
        float splash = 0f;
        for(Weapon weapon : missile.weapons){
            splash = Math.max(splash, splash(weapon.bullet, 1));
        }
        float need = TeaseRules.need(splash, unit.hitSize, missile.hitSize, 0f, 0f);
        return TeaseRules.jink(unit.speed, unit.accel, unit.drag, need, missile.speed, missile.rotateSpeed,
            missile.lifetime);
    }

    /** Радиус, в котором достанется стоящему рядом с местом попадания, вместе с осколками. */
    private static float splash(BulletType bullet, int depth){
        float radius = bullet.splashDamage > 0f ? Math.max(0f, bullet.splashDamageRadius) : 0f;
        BulletType frag = bullet.fragBullet;
        if(frag != null && depth < spawnDepth) radius = Math.max(radius, splash(frag, depth + 1));
        return radius;
    }

    /** Боеприпас обычной турели; у лучевых турелей уворачиваться не от чего. */
    private static @Nullable BulletType ammo(Building build){
        if(!(build instanceof Turret.TurretBuild turret) || build instanceof LaserTurret.LaserTurretBuild
            || build instanceof ContinuousTurret.ContinuousTurretBuild || !turret.hasAmmo()) return null;
        return turret.peekAmmo();
    }
}
