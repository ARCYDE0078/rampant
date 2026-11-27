package rampant.ai;

import arc.math.*;
import arc.util.*;
import mindustry.ai.types.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import rampant.*;
import rampant.logic.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * Обычный наземный ИИ игры, но дорогу к ядру выбирает в обход турелей, копится с отрядом перед
 * огнём и отступает вместе с ним. Саппорт держится за спиной у крепкого союзника, а дальнобойный
 * расстреливает турели, оставаясь вне их досягаемости.
 */
public class RampantGroundAI extends GroundAI implements SquadMember{
    private final Brain brain;
    private final GroundSteering steering;
    private final SupportSteering support;
    private final KiteSteering kite;
    private final Member member = new Member(this);
    private final StuckWatch watch = new StuckWatch();
    /** kiting живёт до следующего хода: по нему же наводится оружие в начале следующего тика. */
    private boolean following, fleeing, kiting;
    /** Идёт ли юнит сейчас по нашей воле - только это проверяет антизастревание. */
    private boolean going;

    public RampantGroundAI(Brain brain){
        this.brain = brain;
        steering = new GroundSteering(brain);
        support = new SupportSteering(steering);
        kite = new KiteSteering(brain);
    }

    @Override
    public void updateMovement(){
        steering.clear();
        following = fleeing = kiting = going = false;
        act();
        //занят другим - выбранная турель забыта, и оружие снова наводится как обычно
        if(!kiting) kite.drop();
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
            if(brain.uses(Tactic.kiting) && !brain.squads.charging(this, unit) && kite.step(this, unit)){
                kiting = true;
                going = kite.walking;
                Building turret = kite.aim(unit);
                if(turret != null) aimAt(turret);
                return;
            }
        }
        super.updateMovement();
    }

    /** Наводит на турель всё, что уже достаёт, не дожидаясь, пока игра сама перевыберет цель. */
    private void aimAt(Building turret){
        target = turret;
        for(WeaponMount mount : unit.mounts){
            if(!KiteSteering.hitsGround(mount.weapon)) continue;
            if(unit.within(turret, mount.weapon.range() + turret.block.size * tilesize / 2f)) mount.target = turret;
        }
    }

    @Override
    public Teamc findTarget(float x, float y, float range, boolean air, boolean ground){
        Building turret = kiting && ground ? kite.aim(unit) : null;
        if(turret != null && Mathf.within(x, y, turret.x, turret.y, range + turret.block.size * tilesize / 2f)){
            return turret;
        }
        return super.findTarget(x, y, range, air, ground);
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

    /** Обстреливал ли на последнем ходу турель с безопасного расстояния. */
    public boolean kiting(){
        return kiting;
    }

    /** Эта турель, или null. */
    public @Nullable Building kiteTarget(){
        return kiting ? kite.aim(unit) : null;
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
