package rampant.intel;

import arc.struct.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.blocks.power.*;
import mindustry.world.meta.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/**
 * Следит за энергией обороны, с которой воюет каждая команда ИИ: сетей, питающих турели, силовые щиты
 * и ремонт. Минусом считается то же, что показывает игра, - потребление выше производства; заряд
 * батарей в расчёт не берётся.
 */
public class PowerWatch{
    private static final float lookTicks = 30f;
    private static final BlockFlag[] defense = {
        BlockFlag.turret, BlockFlag.shield, BlockFlag.repair, BlockFlag.blockRepair
    };

    private final IntMap<PowerRules.Meter> meters = new IntMap<>();
    private final ObjectSet<PowerGraph> graphs = new ObjectSet<>();
    private float clock, timer;

    public void clear(){
        if(meters.size == 0 && clock == 0f) return;
        meters.clear();
        graphs.clear();
        clock = timer = 0f;
    }

    public void update(float delta, Seq<Team> teams){
        clock += delta;
        timer -= delta;
        if(timer > 0f) return;
        timer = lookTicks;
        for(int i = 0; i < teams.size; i++){
            Team team = teams.get(i);
            PowerRules.Meter meter = meters.get(team.id);
            if(meter == null) meters.put(team.id, meter = new PowerRules.Meter());
            meter.note(lacking(team), clock);
        }
        //не держим ссылки на сети: игра пересобирает их при каждой перестройке
        graphs.clear();
    }

    /** Не хватает ли обороне против этой команды энергии уже несколько секунд. */
    public boolean low(Team team){
        PowerRules.Meter meter = meters.get(team.id);
        return meter != null && meter.low(clock);
    }

    /** Было ли такое в последние минуты. */
    public boolean recent(Team team){
        PowerRules.Meter meter = meters.get(team.id);
        return meter != null && meter.recent(clock);
    }

    private boolean lacking(Team team){
        graphs.clear();
        float demand = 0f, shortfall = 0f;
        for(BlockFlag flag : defense){
            Seq<Building> found = indexer.getEnemy(team, flag);
            for(int i = 0; i < found.size; i++){
                Building build = found.get(i);
                if(build.team == Team.derelict || build.power == null || build.block.consPower == null) continue;
                PowerGraph graph = build.power.graph;
                //постройка, ни к чему не подключённая, - не минус по энергии, а просто брошенная
                if(graph.all.size < 2 || !graphs.add(graph) || !graph.hasPowerBalanceSamples()) continue;
                demand += graph.getLastScaledPowerOut();
                shortfall += Math.max(0f, -graph.getPowerBalance());
            }
        }
        return PowerRules.lacking(shortfall, demand);
    }
}
