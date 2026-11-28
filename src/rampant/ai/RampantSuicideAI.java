package rampant.ai;

import arc.util.*;
import mindustry.entities.*;
import mindustry.ai.types.*;
import mindustry.gen.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

/** ИИ ползунов игры: бросаются на цель так же, но идут к ней в обход турелей и всей стаей. */
public class RampantSuicideAI extends SuicideAI implements SquadMember, Rider{
    private final Brain brain;
    private final GroundSteering steering;
    private final Member member = new Member(this);
    private final Ride ride = new Ride();
    /** Стоял ли на последнем ходу, дожидаясь транспорта. */
    private boolean awaiting;
    private final StuckWatch watch = new StuckWatch();
    private final Dodge dodge = new Dodge();
    private boolean dodging;

    public RampantSuicideAI(Brain brain){
        this.brain = brain;
        steering = new GroundSteering(brain);
    }

    /** Игра ведёт ползуна прямо отсюда, updateMovement у него не зовётся. */
    @Override
    public void updateUnit(){
        steering.clear();
        //кому есть кого подорвать, тот не ждёт и не уворачивается
        boolean busy = Units.closestTarget(unit.team, unit.x, unit.y, unit.range()) != null;
        awaiting = !busy && ride.awaited(brain, unit);
        dodging = !busy && !awaiting && dodge.step(brain, unit, false);
        if(awaiting || dodging){
            unit.controlWeapons(false, false);
        }else{
            super.updateUnit();
        }
        watch.update(Time.delta, unit.x, unit.y, steering.routing && !steering.holding && !awaiting && !dodging);
    }

    public boolean dodging(){
        return dodging;
    }

    /**
     * У высаженного десантом один взрыв, и он для целей скопления: бросается на них, на вражеских
     * юнитов рядом и на то, что загородило дорогу, а прочие постройки по соседству не трогает.
     */
    @Override
    public Teamc target(float x, float y, float range, boolean air, boolean ground){
        Airdrop mission = ride.mission(brain);
        //застрявшего на время ведёт одна игра, без наших хитростей
        if(mission == null || watch.fallingBack()) return super.target(x, y, range, air, ground);
        Building aim = mission.target(unit, range, null);
        if(aim != null) return aim;
        Unit enemy = Units.closestEnemy(unit.team, x, y, range, u -> u.checkTarget(air, ground));
        return enemy != null ? enemy : steering.blocker(this, unit);
    }

    @Override
    public void pathfind(int pathTarget, boolean stopAtTargetTile, boolean avoidance){
        if(watch.fallingBack() || brain.squads.charging(this, unit)
            || !steering.step(this, unit, pathTarget, stopAtTargetTile, avoidance)){
            super.pathfind(pathTarget, stopAtTargetTile, avoidance);
        }
    }

    @Override
    public Member member(){
        return member;
    }

    @Override
    public boolean enlistable(){
        //у высаженного десантом своё дело
        return ride.mission(brain) == null;
    }

    @Override
    public Ride ride(){
        return ride;
    }

    @Override
    public boolean boardable(){
        //унесли бы обратно
        return ride.mission(brain) == null;
    }

    /** Ждал ли на последнем ходу транспорт. */
    public boolean awaiting(){
        return awaiting;
    }

    @Override
    public boolean canRetreat(){
        return false;
    }

    /** Отдельно в налёт ползуна не берут: это один взрыв. С маленьким отрядом он идёт заодно. */
    @Override
    public boolean canRaid(){
        return false;
    }

    @Override
    public Routes.Slot routeSlot(){
        return steering.slot;
    }

    public boolean routing(){
        return steering.routing;
    }

    public boolean holding(){
        return steering.holding;
    }

    public boolean fallingBack(){
        return watch.fallingBack();
    }
}
