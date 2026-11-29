package rampant.intel;

import arc.util.*;
import mindustry.content.*;
import mindustry.entities.bullet.*;
import mindustry.entities.pattern.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.consumers.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/**
 * Сколько урона в секунду турель способна выдать прямо сейчас, пока ей есть в кого стрелять: с питанием,
 * теплом, ускорением, патронами, охлаждением и правилом карты об уроне построек. Без патронов или
 * питания - 0. Урон одного снаряда берётся из оценки игры (взрыв, пробитие, осколки), всё остальное
 * повторяет то, как турель перезаряжается и стреляет.
 */
final class TurretFire{
    /** Ракета внутри ракеты - ещё можно, глубже не заглядываем: боеприпас мода может ссылаться сам на себя. */
    private static final int spawnDepth = 2;

    private TurretFire(){}

    static float dps(BaseTurret.BaseTurretBuild turret){
        //без питания, обязательной жидкости или выключенная процессором турель не опасна
        if(turret.potentialEfficiency <= 0f) return 0f;

        //у притягивающего луча (параллакс) оценка игры равна 0, пока ему некого держать, а КПД обнуляется
        //вместе с потреблением. Нам нужна угроза «если подлететь», поэтому берём возможный КПД
        if(turret instanceof TractorBeamTurret.TractorBeamBuild beam){
            return ((TractorBeamTurret)beam.block).damage * 60f * beam.potentialEfficiency
                * beam.coolantMultiplier * beam.timeScale() * state.rules.blockDamage(beam.team);
        }
        if(!(turret instanceof Turret.TurretBuild build)) return turret.estimateDps();

        if(!build.hasAmmo()) return 0f;
        BulletType ammo = build.peekAmmo();
        if(ammo == null) return 0f;
        Turret type = (Turret)build.block;
        float efficiency = efficiency(build, type);
        if(!(efficiency > 0f)) return 0f;

        float value;
        if(build instanceof LaserTurret.LaserTurretBuild laser){
            value = laser(laser, ammo, efficiency);
        }else if(build instanceof ContinuousTurret.ContinuousTurretBuild){
            value = continuous((ContinuousTurret)type, build, ammo, efficiency);
        }else{
            value = volleys(type, build, ammo, efficiency);
        }
        return value * state.rules.blockDamage(build.team);
    }

    /** КПД «если начнёт стрелять»: сам по себе он у простаивающей турели нулевой, а тепло в него не входит. */
    private static float efficiency(Turret.TurretBuild build, Turret type){
        float efficiency = build.potentialEfficiency;
        if(type.heatRequirement > 0f){
            efficiency *= Math.min(Math.max(build.heatReq / type.heatRequirement, build.cheating() ? 1f : 0f),
                type.maxHeatEfficiency);
        }
        return efficiency;
    }

    private static float volleys(Turret type, Turret.TurretBuild build, BulletType ammo, float efficiency){
        return FireRules.volleys(type.reload, reloadRate(type, build, ammo, efficiency)) * pellets(type, ammo)
            * perShot(ammo, 0);
    }

    /** Сколько «тиков перезарядки» набирается за один настоящий. */
    private static float reloadRate(Turret type, Turret.TurretBuild build, BulletType ammo, float efficiency){
        //сколько «тиков игры турели» проходит за один настоящий
        float step = build.timeScale() * efficiency;
        return step * ammo.reloadMultiplier * coolantBoost(type, build, step);
    }

    /** Сколько тиков проходит между выстрелами; бесконечность - стрелять она не может. */
    static float period(Turret.TurretBuild build, BulletType ammo){
        Turret type = (Turret)build.block;
        float efficiency = efficiency(build, type);
        float rate = efficiency > 0f ? reloadRate(type, build, ammo, efficiency) : 0f;
        return rate > 0f ? type.reload / rate : Float.POSITIVE_INFINITY;
    }

    private static float coolantBoost(Turret type, Turret.TurretBuild build, float step){
        ConsumeLiquidBase coolant = type.coolant;
        if(coolant == null || build.liquids == null) return 1f;

        //пока турель не стреляет, сама игра отвечает, что охлаждения нет: считаем по баку
        Liquid liquid;
        if(coolant instanceof ConsumeLiquidFilter filter){
            liquid = filter.getConsumed(build);
        }else{
            liquid = coolant instanceof ConsumeLiquid one ? one.liquid : build.liquids.current();
        }
        if(liquid == null) return 1f;

        float share = FireRules.tankShare(build.liquids.get(liquid),
            coolant.amount * step * coolant.multiplier.get(build));
        return FireRules.coolantBoost(coolant.amount * share, liquid.heatCapacity, type.coolantMultiplier);
    }

    /** Мелтдаун и ему подобные: луч горит, потом турель остывает - тем быстрее, чем лучше охлаждение. */
    private static float laser(LaserTurret.LaserTurretBuild laser, BulletType ammo, float efficiency){
        float continuous = ammo.continuousDamage();
        if(continuous < 0f) return laser.estimateDps();

        LaserTurret type = (LaserTurret)laser.block;
        float scale = laser.timeScale();
        //чем выше КПД, тем дольше луч: так считает игра
        float beam = type.shootDuration * efficiency / scale;

        float cooling;
        if(type.coolant == null){
            cooling = efficiency * scale;
        }else{
            Liquid liquid = laser.liquids.current();
            float used = laser.cheating() ? type.coolant.amount : Math.min(laser.liquids.get(liquid), type.coolant.amount);
            cooling = used * scale * liquid.heatCapacity * type.coolantMultiplier;
            //сухая, но с готовым зарядом или горящим лучом: этот луч достанется кому-то целиком.
            //Оцениваем так, будто в баке вода
            if(!(cooling > 0f) && (laser.bullets.any() || laser.reloadCounter <= 0f)){
                cooling = type.coolant.amount * scale * Liquids.water.heatCapacity * type.coolantMultiplier;
            }
        }
        float cool = cooling > 0f ? type.reload / cooling : Float.POSITIVE_INFINITY;
        return continuous * pellets(type, ammo) * FireRules.duty(beam, cool);
    }

    /** Непрерывные турели. Оценка игры у жидкостной берёт пустую заглушку вместо настоящего боеприпаса. */
    private static float continuous(ContinuousTurret type, Turret.TurretBuild build, BulletType ammo, float efficiency){
        float continuous = ammo.continuousDamage();
        if(continuous < 0f) return build.estimateDps();
        float value = continuous * pellets(type, ammo);
        if(type.scaleDamageEfficiency) value *= Math.min(efficiency, 1f) * build.timeScale();
        return value;
    }

    private static int pellets(Turret type, BulletType ammo){
        ShootPattern pattern = ammo.shootPattern != null ? ammo.shootPattern : type.shoot;
        return Intel.bullets(pattern);
    }

    /** Урон одного снаряда. */
    private static float perShot(BulletType bullet, int depth){
        @Nullable UnitType spawned = bullet.spawnUnit != null ? bullet.spawnUnit : bullet.despawnUnit;
        if(spawned == null) return Math.max(0f, bullet.estimateDPS());

        //ракета: игра здесь возвращает урон В СЕКУНДУ получившегося юнита, а нужен урон одного выстрела.
        //Если снаряд превращается в юнита, долетев, то успевает ударить и сам
        float sum = bullet.spawnUnit == null ? Math.max(0f, bullet.damage + bullet.splashDamage * 0.75f) : 0f;
        if(depth < spawnDepth){
            for(Weapon weapon : spawned.weapons){
                sum += perShot(weapon.bullet, depth + 1) * Math.max(1, weapon.shoot.shots);
            }
        }
        return sum;
    }
}
