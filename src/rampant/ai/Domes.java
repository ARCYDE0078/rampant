package rampant.ai;

import arc.math.geom.*;
import arc.struct.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.world.blocks.defense.*;
import mindustry.world.meta.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/**
 * Силовые щиты игрока глазами стрелка. Щиты видны всем (и сквозь туман), поэтому разведка им не нужна.
 * Неразрушимые купола редактора (BaseShield) сюда не входят: прочности у них нет.
 */
final class Domes{
    private final Seq<Building> list = new Seq<>(false, 8, Building.class);

    /** Вражеские щитовые проекторы. Список свой: общий массив игры затирается следующим же запросом. */
    Seq<Building> find(Team team){
        list.clear();
        Seq<Building> found = indexer.getEnemy(team, BlockFlag.shield);
        for(int i = 0; i < found.size; i++){
            Building build = found.get(i);
            if(build.team != Team.derelict && build instanceof ForceProjector.ForceBuild) list.add(build);
        }
        return list;
    }

    /** Найденные последним поиском. */
    Seq<Building> list(){
        return list;
    }

    void clear(){
        list.clear();
    }

    /** Стоит ли купол прямо сейчас. */
    static boolean up(ForceProjector.ForceBuild dome){
        return !dome.broken && dome.realRadius() > 1f;
    }

    static boolean covers(ForceProjector.ForceBuild dome, float x, float y){
        ForceProjector block = (ForceProjector)dome.block;
        return up(dome) && Intersector.isInRegularPolygon(block.sides, dome.x, dome.y, dome.realRadius(),
            block.shieldRotation, x, y);
    }

    /** Прикрыта ли точка хоть одним куполом из последнего поиска. */
    boolean covered(float x, float y){
        for(int i = 0; i < list.size; i++){
            if(covers((ForceProjector.ForceBuild)list.get(i), x, y)) return true;
        }
        return false;
    }

    /** Сколько прочности у купола осталось. */
    static float left(ForceProjector.ForceBuild dome){
        ForceProjector block = (ForceProjector)dome.block;
        return block.shieldHealth + block.phaseShieldBoost * dome.phaseHeat - dome.buildup;
    }

    /** Сколько прочности купол возвращает в секунду. */
    static float regen(ForceProjector.ForceBuild dome){
        ForceProjector block = (ForceProjector)dome.block;
        float heat = block.coolantConsumer != null && block.coolantConsumer.efficiency(dome) > 0f
            ? dome.liquids.current().heatCapacity : -1f;
        return ShieldRules.regen(block.cooldownNormal, block.cooldownLiquid, heat, dome.timeScale());
    }
}
