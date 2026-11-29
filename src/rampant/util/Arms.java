package rampant.util;

import mindustry.entities.bullet.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.type.weapons.*;

/** Что умеют орудия юнита. */
public final class Arms{
    private Arms(){}

    /** Стреляет ли этим орудием обычный ИИ по наземным целям. */
    public static boolean hitsGround(Weapon weapon){
        return weapon.controllable && weapon.aiControllable && !weapon.noAttack && weapon.bullet.collidesGround;
    }

    /** Докуда достаёт самое дальнее из орудий по земле; 0 - стрелять по ней нечем. */
    public static float groundRange(UnitType type){
        float best = 0f;
        var weapons = type.weapons;
        for(int i = 0; i < weapons.size; i++){
            if(hitsGround(weapons.get(i))) best = Math.max(best, weapons.get(i).range());
        }
        return best;
    }

    /** Радиус орудия, сбивающего чужие снаряды, или 0, если такого нет. */
    public static float pointDefense(UnitType type){
        float best = 0f;
        var weapons = type.weapons;
        for(int i = 0; i < weapons.size; i++){
            Weapon weapon = weapons.get(i);
            if(weapon instanceof PointDefenseWeapon || weapon instanceof PointDefenseBulletWeapon){
                best = Math.max(best, weapon.range());
            }
        }
        return best;
    }

    /** Снесёт ли орудие постройку, по которой им бьют. Взрыв вместе с собой не в счёт. */
    public static boolean breaks(Weapon weapon){
        BulletType bullet = weapon.bullet;
        if(!hitsGround(weapon) || bullet.killShooter || !(bullet.buildingDamageMultiplier > 0f)) return false;
        //ракета долетает до того места, куда целились, и взрывается там
        if(bullet.spawnUnit != null) return true;
        //попадание в постройку на пути или навесной взрыв там, куда наводились
        return bullet.collidesTiles && bullet.damage + bullet.splashDamage > 0f
            || bullet.scaleLife && bullet.splashDamage > 0f;
    }

    /** Может ли юнит сам разнести стену на дороге: тогда она для него не преграда, а задержка. */
    public static boolean breaker(Unit unit){
        var weapons = unit.type.weapons;
        for(int i = 0; i < weapons.size; i++){
            if(breaks(weapons.get(i))) return true;
        }
        return false;
    }
}
