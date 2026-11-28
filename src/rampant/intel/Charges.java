package rampant.intel;

import arc.struct.*;
import mindustry.gen.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.meta.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/**
 * Турели, чей выстрел виден заранее - сперва заряд, потом удар (копейщик), - и притом не бьющие по
 * воздуху: от такого выстрела спасает взлёт. Список редко меняется, поэтому обновляется раз в секунду,
 * а заряжается ли турель, смотрят уже по ней самой.
 */
public class Charges{
    private static final float refreshTicks = 60f;

    private final Seq<Turret.TurretBuild> list = new Seq<>();
    private float timer;

    public int size(){
        return list.size;
    }

    public Turret.TurretBuild get(int i){
        return list.get(i);
    }

    public void clear(){
        list.clear();
        timer = 0f;
    }

    public void update(float delta, Seq<Intel> intels){
        timer -= delta;
        if(timer > 0f) return;
        timer = refreshTicks;
        list.clear();
        for(int i = 0; i < intels.size; i++){
            //список общий и переиспользуется игрой - разбираем сразу
            Seq<Building> turrets = indexer.getEnemy(intels.get(i).team, BlockFlag.turret);
            for(int j = 0; j < turrets.size; j++){
                if(turrets.get(j) instanceof Turret.TurretBuild build && build.block instanceof Turret block
                    && block.targetGround && !block.targetAir && block.shoot.firstShotDelay >= HopRules.minCharge
                    //у нескольких команд ИИ враги общие
                    && !list.contains(build, true)) list.add(build);
            }
        }
    }
}
