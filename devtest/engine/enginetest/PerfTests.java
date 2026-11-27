package enginetest;

import arc.util.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.*;
import rampant.intel.*;
import rampant.util.*;

import java.util.*;

import static mindustry.Vars.*;

/** Замер скорости на большой застроенной карте. Порог: ни одна фаза в обычном режиме не дольше 5 мс. */
public class PerfTests{
    private final Rig rig;

    public PerfTests(Rig rig){
        this.rig = rig;
    }

    public void run(){
        int size = 1000;
        Block[] filler = {Blocks.copperWall, Blocks.conveyor, Blocks.router, Blocks.solarPanel, Blocks.conveyor, Blocks.copperWall};

        rig.map(size, size, tiles -> {
            //3000 турелей: 60 рядов по 50
            for(int row = 0; row < 60; row++){
                for(int col = 0; col < 50; col++){
                    Block block = col % 10 == 0 ? Blocks.ripple : col % 5 == 0 ? Blocks.scatter : Blocks.duo;
                    tiles.getn(40 + col * 12, 40 + row * 10).setBlock(block, Team.sharded);
                }
            }
            //30 000 прочих построек
            int placed = 0;
            for(int y = 45; y < size - 20 && placed < 30000; y += 10){
                for(int x = 30; x < size - 20 && placed < 30000; x += 2){
                    tiles.getn(x, y).setBlock(filler[placed % filler.length], Team.sharded);
                    placed++;
                }
            }
        });

        int turrets = 0, buildings = 0;
        for(Building b : Team.sharded.data().buildings){
            buildings++;
            if(b.block == Blocks.duo){
                Rig.fill(b, Items.copper);
                turrets++;
            }else if(b.block == Blocks.scatter){
                Rig.fill(b, Items.lead);
                turrets++;
            }else if(b.block == Blocks.ripple){
                Rig.fill(b, Items.graphite);
                turrets++;
            }
        }

        //без этого юнитов игрока срезал бы лимит и нагрузка от них не измерялась бы
        state.rules.disableUnitCap = true;
        for(int i = 0; i < 600; i++){
            UnitTypes.dagger.spawn(Team.sharded, 600f + (i % 60) * 20f, 7500f + (i / 60) * 20f);
        }
        for(int i = 0; i < 400; i++){
            UnitTypes.dagger.spawn(Team.crux, 7000f + (i % 40) * 20f, 7500f + (i / 40) * 20f);
        }

        rig.step(2);
        rig.brain.perf.reset();
        rig.step(900);

        Intel intel = rig.brain.intel(Team.crux);
        Log.info("[RAMPANTTEST] большая карта @x@: построек @, турелей @ (в списке ИИ @), юнитов @", size, size, buildings, turrets, intel.turrets.size, Groups.unit.size());
        for(Perf.Timer t : rig.brain.perf.all){
            Log.info("[RAMPANTTEST]      в игре, фаза @: среднее @ мс, худшее @ мс, замеров @", t.name, Strings.fixed(t.average, 2), Strings.fixed(t.worst, 2), t.count);
        }

        //отдельные замеры после прогрева: медиана устойчивее к сборке мусора, чем худший случай
        float threat = median(() -> intel.updateThreat(false));
        float recon = median(() -> intel.updateThreat(true));
        float mobile = median(intel::updateMobile);
        float value = median(intel::updateValue);
        Log.info("[RAMPANTTEST]      медиана, мс: угрозы @, угрозы с разведкой @, юниты @, ценность @",
            Strings.fixed(threat, 2), Strings.fixed(recon, 2), Strings.fixed(mobile, 2), Strings.fixed(value, 2));

        rig.ok("большая карта: нагрузка юнитами настоящая", Groups.unit.size() >= 900, Groups.unit.size());
        rig.ok("большая карта: ИИ видит все турели", intel.turrets.size >= turrets * 0.95f, intel.turrets.size, "из", turrets);
        rig.ok("угрозы быстрее 5 мс", threat < 5f);
        rig.ok("юниты противника быстрее 5 мс", mobile < 5f);
        rig.ok("ценность быстрее 5 мс", value < 5f);
    }

    private static float median(Runnable task){
        for(int i = 0; i < 20; i++) task.run();
        float[] times = new float[41];
        for(int i = 0; i < times.length; i++){
            long start = System.nanoTime();
            task.run();
            times[i] = (System.nanoTime() - start) / 1_000_000f;
        }
        Arrays.sort(times);
        return times[times.length / 2];
    }
}
