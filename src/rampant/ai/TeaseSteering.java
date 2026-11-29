package rampant.ai;

import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import mindustry.ai.types.*;
import mindustry.core.*;
import mindustry.entities.*;
import mindustry.gen.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Дразнилка в движении: ездит по дуге вокруг турели и разворачивается так, чтобы выпущенное по ней
 * легло мимо. Берущую упреждение турель обманывает разворот сразу после выстрела, от ракеты - рывок,
 * когда довернуть та уже не успеет. Под целящей прямо в юнит достаточно не стоять.
 */
final class TeaseSteering{
    /** Дальше стольких от своей дуги ещё идут к ней напрямик. */
    private static final float approachGap = 80f;
    /** На такой ошибке в расстоянии до турели поправка берёт на себя почти весь ход. */
    private static final float correct = 40f, maxRadial = 0.7f;
    /** На сколько вперёд щупать дорогу: упёрся в стену - разворачивайся. */
    private static final float probe = 16f;
    /** Выстрел или ракета, нацеленные так близко от юнита, считаются выпущенными по нему. */
    private static final float aimSlack = 40f;
    /** Ракеты дальше этого ещё не повод суетиться. */
    private static final float missileSight = 480f;
    private static final Vec2 move = new Vec2();

    /** Пытался ли на последнем ходу идти к своему месту: ездящий по дуге не может застрять на дороге. */
    boolean walking;

    private final Vec2 plan = new Vec2();
    private final IntSet jinked = new IntSet();
    /** Куда крутим вокруг турели: 1 - против часовой стрелки, -1 - по ней. */
    private int side = 1;
    private int pos = -1, shots;
    private boolean approaching;
    private float sinceTurn;
    /** Сколько ещё тиков летит выпущенное по нам. */
    private float incoming;
    /** Сколько раз разворачивались из-за выстрелов и ракет - для проверок. */
    int turns;

    void drop(){
        pos = -1;
    }

    /**
     * Следит за выстрелами и решает, куда ехать. Зовётся каждый ход до уклонения от артиллерии: тому
     * нужно знать, куда юнит собрался.
     *
     * @return намеченный курс в долях скорости
     */
    Vec2 plan(Unit unit, Teases.Post post){
        Building build = world.build(post.pos);
        Turret.TurretBuild turret = build instanceof Turret.TurretBuild t && t.team != unit.team ? t : null;
        float angle = Mathf.angle(unit.x - post.x, unit.y - post.y);
        float offset = TeaseRules.offset(post.arc, angle);
        if(pos != post.pos){
            pos = post.pos;
            shots = turret == null ? 0 : turret.totalShots;
            side = offset > 0f ? -1 : 1;
            sinceTurn = TeaseRules.minTurn;
            incoming = 0f;
            jinked.clear();
        }
        sinceTurn += Time.delta;
        incoming = Math.max(0f, incoming - Time.delta);

        float distance = unit.dst(post.x, post.y);
        float ux = Mathf.cosDeg(angle), uy = Mathf.sinDeg(angle);
        //скорость вдоль дуги: плюс - против часовой
        float along = unit.vel.x * -uy + unit.vel.y * ux;
        if(turret != null) watchTurret(unit, turret, distance, along);
        watchMissiles(unit, along);

        approaching = distance > post.radius + approachGap;
        if(approaching){
            return plan.set(post.x + Angles.trnsx(post.arc, post.radius) - unit.x,
                post.y + Angles.trnsy(post.arc, post.radius) - unit.y).nor();
        }

        float edge = TeaseRules.edge(post.radius, incoming > 0f);
        if(offset * side > edge){
            if(sinceTurn >= TeaseRules.minTurn) turn(offset > 0f ? -1 : 1);
        }else if(incoming <= 0f && sinceTurn >= TeaseRules.idleTurn){
            turn(-side);
        }

        float radial = Mathf.clamp((post.radius - distance) / correct, -maxRadial, maxRadial);
        float tangent = Mathf.sqrt(1f - radial * radial) * side;
        return plan.set(ux * radial - uy * tangent, uy * radial + ux * tangent);
    }

    private void turn(int to){
        if(to == side) return;
        side = to;
        sinceTurn = 0f;
    }

    /** Разворот из-за выстрела: против нынешнего хода - прицел взят туда, куда он ведёт. */
    private void dodgeTurn(float along){
        if(sinceTurn < TeaseRules.minTurn) return;
        side = TeaseRules.turn(along, side);
        sinceTurn = 0f;
        turns++;
    }

    private void watchTurret(Unit unit, Turret.TurretBuild turret, float distance, float along){
        int now = turret.totalShots;
        if(now == shots) return;
        shots = now;
        if(turret.target != unit) return;
        float flight = Evasion.flight(turret, unit.type, distance);
        if(flight < 0f) return;
        incoming = Math.max(incoming, flight);
        //на ракету разворачиваются не сейчас, а перед самым ударом; не берущей упреждение хватает хода
        if(Evasion.leads(turret)) dodgeTurn(along);
    }

    private void watchMissiles(Unit unit, float along){
        Units.nearbyEnemies(unit.team, unit.x, unit.y, missileSight, other -> {
            if(!(other.controller() instanceof MissileAI missile) || missile.shooter == null
                || jinked.contains(other.id)
                || !unit.within(missile.shooter.aimX, missile.shooter.aimY, aimSlack)) return;
            float lead = Evasion.jink(other.type, unit.type);
            float speed = Math.max(other.type.speed, 0.5f);
            if(lead < 0f || unit.dst(other) > lead * speed) return;
            jinked.add(other.id);
            incoming = Math.max(incoming, lead);
            dodgeTurn(along);
        });
    }

    /** Ведёт юнит по намеченному. @return false - до своей дуги ещё идти не напрямик */
    boolean step(RampantGroundAI ai, Unit unit, Teases.Post post){
        walking = false;
        if(approaching){
            float x = post.x + Angles.trnsx(post.arc, post.radius), y = post.y + Angles.trnsy(post.arc, post.radius);
            if(!DirectPath.clear(ai.mines(), unit, x, y)) return false;
            walking = true;
            unit.movePref(move.set(plan).setLength(ai.prefSpeed()));
            ai.faceTarget();
            return true;
        }

        float reach = unit.hitSize / 2f + probe;
        if(!open(ai, unit, unit.x + plan.x * reach, unit.y + plan.y * reach)){
            //впереди стена или вода: в другую сторону, а пока только держим расстояние
            if(sinceTurn >= TeaseRules.minTurn) turn(-side);
            float angle = Mathf.angle(unit.x - post.x, unit.y - post.y);
            float off = Mathf.clamp((post.radius - unit.dst(post.x, post.y)) / correct, -maxRadial, maxRadial);
            plan.trns(angle, off);
            if(!open(ai, unit, unit.x + Mathf.cosDeg(angle) * Math.signum(off) * reach,
                unit.y + Mathf.sinDeg(angle) * Math.signum(off) * reach)) plan.setZero();
        }
        unit.movePref(move.set(plan).scl(ai.prefSpeed()));
        ai.faceTarget();
        return true;
    }

    private static boolean open(RampantGroundAI ai, Unit unit, float x, float y){
        int tx = World.toTile(x), ty = World.toTile(y);
        return (tx == unit.tileX() && ty == unit.tileY()) || DirectPath.passable(ai.mines(), unit, tx, ty);
    }
}
