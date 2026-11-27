package rampant.ai;

import arc.util.*;
import mindustry.ai.types.*;
import mindustry.gen.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

/**
 * Обычный наземный ИИ игры, но дорогу к ядру выбирает в обход турелей, копится с отрядом перед
 * огнём и отступает вместе с ним, а если юнит - саппорт, держится за спиной у крепкого союзника.
 */
public class RampantGroundAI extends GroundAI implements SquadMember{
    private final Brain brain;
    private final GroundSteering steering;
    private final SupportSteering support;
    private final Member member = new Member(this);
    private final StuckWatch watch = new StuckWatch();
    private boolean following, fleeing;
    /** Идёт ли юнит сейчас по нашей воле - только это проверяет антизастревание. */
    private boolean going;

    public RampantGroundAI(Brain brain){
        this.brain = brain;
        steering = new GroundSteering(brain);
        support = new SupportSteering(steering);
    }

    @Override
    public void updateMovement(){
        steering.clear();
        following = fleeing = going = false;
        act();
        if(steering.routing && !steering.holding) going = true;
        watch.update(Time.delta, unit.x, unit.y, going);
    }

    private void act(){
        //застрявшего на время ведёт одна игра, без наших хитростей
        if(!watch.fallingBack()){
            Refuge refuge = brain.squads.retreatOf(this, unit);
            if(refuge != null){
                boolean away = !refuge.arrived(unit.x, unit.y);
                if(RetreatSteering.step(brain, this, this, unit, refuge)){
                    fleeing = true;
                    going = away;
                    return;
                }
            }
            if(brain.uses(Tactic.support)){
                Unit anchor = member.anchor();
                if(anchor != null && support.follow(this, unit, anchor)){
                    following = true;
                    going = support.walking;
                    return;
                }
            }
        }
        super.updateMovement();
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
    public boolean canRetreat(){
        //застрявший отхода не слушает, и отряду незачем ждать его в убежище
        return !watch.fallingBack();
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

    /** Отступал ли на последнем ходу. */
    public boolean fleeing(){
        return fleeing;
    }

    /** Отдан ли сейчас обычному ИИ из-за того, что застрял. */
    public boolean fallingBack(){
        return watch.fallingBack();
    }
}
