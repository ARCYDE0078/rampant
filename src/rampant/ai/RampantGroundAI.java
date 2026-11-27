package rampant.ai;

import mindustry.ai.types.*;
import mindustry.gen.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

/**
 * Обычный наземный ИИ игры, но дорогу к ядру выбирает в обход турелей, копится с отрядом перед
 * огнём, а если юнит - саппорт, держится за спиной у крепкого союзника.
 */
public class RampantGroundAI extends GroundAI implements SquadMember{
    private final Brain brain;
    private final GroundSteering steering;
    private final SupportSteering support;
    private final Member member = new Member(this);
    private boolean following;

    public RampantGroundAI(Brain brain){
        this.brain = brain;
        steering = new GroundSteering(brain);
        support = new SupportSteering(steering);
    }

    @Override
    public void updateMovement(){
        following = false;
        if(brain.uses(Tactic.support)){
            Unit anchor = member.anchor();
            if(anchor != null && support.follow(this, unit, anchor)){
                following = true;
                return;
            }
        }
        super.updateMovement();
    }

    @Override
    public void pathfind(int pathTarget, boolean stopAtTargetTile, boolean avoidance){
        if(!steering.step(this, unit, pathTarget, stopAtTargetTile, avoidance)){
            super.pathfind(pathTarget, stopAtTargetTile, avoidance);
        }
    }

    @Override
    public Member member(){
        return member;
    }

    @Override
    public Routes.Slot routeSlot(){
        return steering.slot;
    }

    /** Шёл ли юнит по нашему маршруту на последнем ходу. */
    public boolean routing(){
        return steering.routing;
    }

    /** Ждал ли своих на последнем шаге по дороге. */
    public boolean holding(){
        return steering.holding;
    }

    /** Бежал ли напрямик в пролом. */
    public boolean rushing(){
        return steering.rushing;
    }

    /** Вёл ли на последнем ходу себя как саппорт при опекаемом. */
    public boolean following(){
        return following;
    }
}
