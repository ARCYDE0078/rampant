package rampant.ai;

import arc.util.*;
import mindustry.ai.types.*;
import mindustry.gen.*;
import rampant.*;
import rampant.path.*;
import rampant.squad.*;

import static mindustry.Vars.*;

/**
 * ИИ летающей поддержки Эрекира: тот же, но с перевозкой наземных, когда есть кого везти. Достающий
 * по земле дальше зениток не таскается за сильными, а осаждает турели со своей огневой точки.
 */
public class RampantFollowAI extends FlyingFollowAI implements Carrier, Routes.Routed, Perimeter.Besieger{
    private final Brain brain;
    private final TransportSteering transport;
    private final Perimeter.Siege siege = new Perimeter.Siege();
    /** Турель, которую осаждали на последнем ходу, или null. */
    private @Nullable Building aim;

    public RampantFollowAI(Brain brain){
        this.brain = brain;
        transport = new TransportSteering(brain);
    }

    @Override
    public void updateMovement(){
        aim = null;
        Perimeter.Post post = brain.squads.perimeter.post(this, unit);
        //начатый рейс важнее, а за новый при готовой огневой точке не берутся
        if(transport.step(this, unit, post == null)) return;
        if(post == null){
            super.updateMovement();
            return;
        }

        unloadPayloads();
        //после осады спутника игра выберет заново
        following = null;
        aim = world.build(post.pos);
        target = aim;
        SiegeSteering.fly(brain, this, unit, post.x, post.y);
        if(inRange(aim)) unit.lookAt(aim);
        else if(unit.moving()) unit.lookAt(unit.vel().angle());
    }

    private boolean inRange(@Nullable Building build){
        return build != null && build.isValid() && unit.within(build, unit.range() + build.hitSize() / 2f);
    }

    /** Турель, которую осаждали на последнем ходу, или null. */
    public @Nullable Building sieging(){
        return aim;
    }

    @Override
    public Teamc findMainTarget(float x, float y, float range, boolean air, boolean ground){
        return aim != null && aim.isValid() ? aim : super.findMainTarget(x, y, range, air, ground);
    }

    @Override
    public Teamc findTarget(float x, float y, float range, boolean air, boolean ground){
        if(ground && aim != null && aim.isValid() && aim.within(x, y, range + aim.hitSize() / 2f)) return aim;
        return super.findTarget(x, y, range, air, ground);
    }

    @Override
    public boolean shouldFaceTarget(){
        return aim != null ? inRange(aim) : super.shouldFaceTarget();
    }

    @Override
    public boolean useFallback(){
        //подмена игры на простой летающий ИИ (не волновые команды) осаду бы отменила
        return siege.post() == null && super.useFallback();
    }

    @Override
    public Perimeter.Siege siege(){
        return siege;
    }

    @Override
    public boolean canBesiege(){
        return !transport.busy();
    }

    @Override
    public TransportSteering transport(){
        return transport;
    }

    @Override
    public Routes.Slot routeSlot(){
        return transport.slot;
    }
}
