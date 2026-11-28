package enginetest;

import arc.*;
import arc.util.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import rampant.*;
import rampant.intel.*;
import rampant.logic.*;
import rampant.util.*;

import java.util.*;

import static mindustry.Vars.*;

/**
 * Замер скорости на большой застроенной карте. Порог 5 мс: медианы разведки и среднее по отрядам.
 * Всплески в игре (разведка, снимок для маршрутов) только пишутся в лог: они зависят от машины и сборки мусора.
 */
public class PerfTests{
    private final Rig rig;

    public PerfTests(Rig rig){
        this.rig = rig;
    }

    private static final int size = 1000;
    private int turrets, buildings;

    /** Большая застроенная карта с заряженными турелями. */
    private void build(){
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

        turrets = 0;
        buildings = 0;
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
    }

    public void run(){
        build();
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

        allTactics();
    }

    /**
     * Толпа из разных родов войск со всеми тактиками сразу. Замеры по фазам не видят работу ИИ самих юнитов,
     * поэтому ещё сравнивается весь тик: тот же бой с выключенным модом и в беспощадном режиме.
     */
    private void allTactics(){
        //первый прогон только греет JIT, иначе первым замеренным достаётся лишнее время
        battle(false);
        float vanilla = battle(false);
        float smart = battle(true);

        Log.info("[RAMPANTTEST]      тик целиком, мс: без мода @, все тактики @", Strings.fixed(vanilla, 2), Strings.fixed(smart, 2));
        float squads = 0f;
        for(Perf.Timer t : rig.brain.perf.all){
            Log.info("[RAMPANTTEST]      все тактики, фаза @: среднее @ мс, худшее @ мс, замеров @", t.name, Strings.fixed(t.average, 2), Strings.fixed(t.worst, 2), t.count);
            if(t == rig.brain.perf.squads) squads = t.average;
        }
        rig.ok("отряды со всеми тактиками в среднем быстрее 5 мс",
            rig.brain.perf.squads.count > 0 && squads < 5f, Strings.fixed(squads, 2));

        Core.settings.put(Experience.setAllTactics, false);
        Core.settings.put(Brain.setEnabled, true);
    }

    /** @return среднее время тика, мс, за 15 секунд боя */
    private float battle(boolean mod){
        Core.settings.put(Brain.setEnabled, mod);
        Core.settings.put(Experience.setAllTactics, mod);
        build();
        UnitType[] mix = {UnitTypes.dagger, UnitTypes.mace, UnitTypes.fortress, UnitTypes.nova, UnitTypes.pulsar,
            UnitTypes.atrax, UnitTypes.crawler, UnitTypes.flare, UnitTypes.zenith, UnitTypes.mega};
        for(int i = 0; i < 400; i++){
            //толпа прямо у переднего края застройки: стрельба и тактики начинаются сразу
            mix[i % mix.length].spawn(Team.crux, 5200f + (i % 40) * 24f, 600f + (i / 40) * 24f);
        }
        rig.step(2);
        rig.brain.perf.reset();
        long start = System.nanoTime();
        rig.step(900);
        return (System.nanoTime() - start) / 1_000_000f / 900f;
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
