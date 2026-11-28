package rampant.ai;

import arc.util.*;
import mindustry.entities.bullet.*;
import mindustry.gen.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/**
 * Подскок умеющего взлетать (ветка новы): на миг оторваться от земли, когда в него вот-вот прилетит от
 * того, кто по воздуху не бьёт, - снаряд миномёта или луч копейщика.
 * <p>
 * Взлетают только на уже начатый выстрел, и турель тратит его впустую. Взлети раньше, она бросила бы цель,
 * сохранив заряд, и выстрелила бы сразу после посадки - так можно прыгать вечно, ни разу не выстрелив.
 * <p>
 * Подскок меняет только высоту: идёт юнит туда же, куда и шёл. В воздухе стрелять нельзя, поэтому под
 * непрерывным огнём без конца не прыгают: напрыгавшись, какое-то время остаются на земле.
 */
final class HopSteering{
    private float until, spent;
    /** Напрыгался. */
    private boolean tired;
    /** Высотой на этом ходу правит подскок: поднимаемся или садимся после него. */
    boolean active;
    /** И поднимаемся ли. */
    boolean rising;

    /** Может ли юнит сейчас спасаться подскоком - тогда из-под таких снарядов отходить незачем. */
    boolean ready(Brain brain, Unit unit){
        return !tired && brain.uses(Tactic.novaFlight) && FlightSteering.able(unit);
    }

    /** Раз в ход, до всего остального: решает, что делать с высотой. */
    void step(Brain brain, Unit unit){
        if(!brain.uses(Tactic.novaFlight) || !FlightSteering.able(unit)){
            active = rising = false;
            return;
        }
        //летящего по своим делам такой огонь и так не достаёт
        if(!tired && (active || !unit.isFlying())){
            float left = threat(brain, unit);
            if(left > 0f){
                float end = Time.time + left + HopRules.after;
                until = active ? Math.max(until, end) : end;
                active = true;
            }
        }
        rising = active && !tired && Time.time < until;
        spent = HopRules.spend(spent, Time.delta, rising);
        if(spent >= HopRules.patience){
            tired = true;
            until = 0f;
        }else if(spent <= 0f){
            tired = false;
        }
        //сели - или садиться некуда: тогда о посадке позаботится полёт
        if(active && !rising && (unit.isGrounded() || !FlightSteering.landable(unit, unit.tileOn()))) active = false;
    }

    /** Сколько тиков до самого позднего из ударов, от которых уже пора взлетать; 0 - таких нет. */
    private static float threat(Brain brain, Unit unit){
        float latest = 0f;
        Shells shells = brain.shells;
        for(int i = 0; i < shells.size(); i++){
            Shells.Shell shell = shells.get(i);
            if(!shell.groundOnly || shell.team == unit.team.id) continue;
            float left = shell.lands - Time.time;
            if(left <= latest || !HopRules.due(left)) continue;
            float radius = DodgeRules.danger(shell.radius, unit.hitSize);
            //и где стоим, и куда придём к падению: артиллерия бьёт на опережение
            if(DodgeRules.hits(unit.x - shell.x, unit.y - shell.y, radius)
                || DodgeRules.hits(unit.x + unit.vel.x * left - shell.x, unit.y + unit.vel.y * left - shell.y, radius)){
                latest = left;
            }
        }
        Charges charges = brain.charges;
        for(int i = 0; i < charges.size(); i++){
            Turret.TurretBuild turret = charges.get(i);
            if(turret.team == unit.team || !turret.charging() || !turret.isValid()) continue;
            BulletType bullet = turret.peekAmmo();
            if(bullet == null || bullet.collidesAir || !bullet.collidesGround) continue;
            float dx = unit.x - turret.x, dy = unit.y - turret.y;
            Turret block = (Turret)turret.block;
            //цель не важна: луч прошивает всех, кто на линии
            if(!HopRules.onBeam(dx, dy, turret.rotation, bullet.range + block.size * tilesize / 2f, unit.hitSize)){
                continue;
            }
            float left = HopRules.chargeLeft(turret.charge, block.shoot.firstShotDelay)
                + HopRules.flight((float)Math.sqrt(dx * dx + dy * dy), bullet.speed);
            if(left > latest && HopRules.due(left)) latest = left;
        }
        return latest;
    }
}
