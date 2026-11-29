package enginetest;

import arc.func.*;
import arc.util.*;
import mindustry.ai.types.*;
import mindustry.content.*;
import mindustry.entities.units.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import mindustry.world.blocks.defense.turrets.*;
import rampant.intel.*;

import static mindustry.Vars.*;

/**
 * Урон турелей в разведке против настоящей стрельбы. Цель стоит на месте, сама не стреляет и не
 * кончается; турели постоянно подают всё нужное. Снаряды здесь без взрыва и осколков: на одной цели
 * такие добавки игровой оценки одного снаряда с настоящим уроном не сравнить.
 */
public class FireTests{
    private static final int warmup = 600;

    private final Rig rig;

    public FireTests(Rig rig){
        this.rig = rig;
    }

    public void run(){
        measure("двойная турель на меди, сухая", Blocks.duo, Items.copper, null, 5, 2400, 0.08f);
        measure("двойная турель на меди с водой", Blocks.duo, Items.copper, Liquids.water, 5, 2400, 0.08f);
        measure("залповая на меди с криогеном", Blocks.salvo, Items.copper, Liquids.cryofluid, 8, 2400, 0.08f);
        measure("двойная на кремнии (скорострельность от патрона)", Blocks.duo, Items.silicon, null, 5, 2400, 0.08f);
        //ракета бьёт взрывом, а оценка одного снаряда, как у игры, берёт от взрыва три четверти
        measure("погибель (урон сидит в ракете)", Blocks.scathe, Items.carbide, Liquids.arkycite, 40, 6000, 0.35f);
        heat();
        measure("мелтдаун с водой", Blocks.meltdown, null, Liquids.water, 10, 6000, 0.12f);
        measure("мелтдаун с криогеном", Blocks.meltdown, null, Liquids.cryofluid, 10, 6000, 0.12f);
        measure("пламя на озоне", Blocks.sublimate, null, Liquids.ozone, 8, 1800, 0.1f);
        measure("пламя на цианогене", Blocks.sublimate, null, Liquids.cyanogen, 8, 1800, 0.1f);
        measure("сияние на азоте", Blocks.lustre, null, Liquids.nitrogen, 12, 1800, 0.1f);
        rules();
    }

    /** Правило карты об уроне построек оценка игры не знает. */
    private void rules(){
        rig.map(80, 80);
        Building duo = rig.turret(Blocks.duo, 40, 40, Items.copper);
        rig.step(60);
        float usual = estimate(duo);
        state.rules.blockDamageMultiplier = 3f;
        rig.step(60);
        float strong = estimate(duo);
        rig.ok("урон построек из правил карты учтён", usual > 0f && Math.abs(strong - usual * 3f) < usual * 0.02f,
            usual, strong);
    }

    /** Без тепла такая турель не стреляет, хотя «возможный КПД» игры об этом молчит. */
    private void heat(){
        rig.map(80, 80);
        Building afflict = rig.place(Blocks.afflict, 40, 40, Team.sharded);
        rig.place(Blocks.powerSource, 38, 40, Team.sharded);
        rig.step(90);
        float cold = estimate(afflict);
        world.tile(38, 41).setBlock(Blocks.heatSource, Team.sharded, 0);
        rig.step(200);
        float hot = estimate(afflict);
        rig.ok("турель без тепла - не угроза, с теплом - угроза", cold == 0f && hot > 0f, cold, hot,
            "тепло", ((Turret.TurretBuild)afflict).heatReq);
    }

    private float estimate(Building turret){
        Intel intel = rig.brain.intel(Team.crux);
        if(intel == null) return -1f;
        for(TurretInfo info : intel.turrets){
            if(info.pos == turret.pos()) return info.dpsGround;
        }
        return -1f;
    }

    private void measure(String name, Block block, @Nullable Item item, @Nullable Liquid liquid, int distance,
                         int ticks, float tolerance){
        rig.map(120, 120);
        int x = 60, y = 60;
        Building turret = rig.place(block, x, y, Team.sharded);
        //источник энергии вплотную слева: у блоков 1×1..4×4 левый край на этом тайле
        if(block.consumesPower) rig.place(Blocks.powerSource, x - (block.size - 1) / 2 - 1, y, Team.sharded);

        float tx = turret.x + (distance + block.size / 2f) * tilesize, ty = turret.y;
        Unit dummy = UnitTypes.dagger.spawn(Team.crux, tx, ty);
        //пустой разум: наш ИИ подменяет только игровые, а этот не ходит и не стреляет
        dummy.controller(new AIController(){
            @Override
            public void updateUnit(){}
        });

        Runnable feed = () -> {
            if(item != null) Rig.fill(turret, item);
            if(liquid != null){
                float room = turret.block.liquidCapacity - turret.liquids.get(liquid);
                if(room > 0f) turret.liquids.add(liquid, room);
            }
        };
        float[] dealt = {0f};
        Cons<Integer> tick = measuring -> {
            feed.run();
            turret.health = turret.maxHealth;
            dummy.set(tx, ty);
            dummy.vel.setZero();
            dummy.clearStatuses();
            dummy.maxHealth = dummy.health = 100000f;
            rig.step(1);
            if(measuring == 1) dealt[0] += 100000f - dummy.health;
        };
        for(int i = 0; i < warmup; i++) tick.get(0);
        float sum = 0f;
        int samples = 0;
        float game = 0f;
        for(int i = 0; i < ticks; i++){
            tick.get(1);
            if(i % 20 == 0){
                sum += estimate(turret);
                game += ((BaseTurret.BaseTurretBuild)turret).estimateDps();
                samples++;
            }
        }
        float real = dealt[0] / ticks * 60f, ours = sum / samples;
        rig.ok("урон в секунду: " + name, real > 0f && Math.abs(ours - real) <= real * tolerance,
            "на деле", Strings.fixed(real, 1), "оценка мода", Strings.fixed(ours, 1),
            "оценка игры", Strings.fixed(game / samples, 1));
    }
}
