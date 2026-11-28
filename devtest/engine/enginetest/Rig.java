package enginetest;

import arc.func.*;
import arc.math.geom.*;
import arc.util.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import rampant.*;

import static mindustry.Vars.*;

/** Общие приёмы стенда: карта, турели, прокрутка тиков и проверки. */
public class Rig{
    public final RampantMod mod;
    public final Brain brain;
    public int passed, failed;

    public Rig(RampantMod mod){
        this.mod = mod;
        brain = mod.brain;
    }

    /** Плоская каменная карта с ядром игрока в левом нижнем углу. Волны включены, но сами не идут. */
    public void map(int w, int h, Cons<Tiles> extra){
        logic.reset();
        state.rules = new Rules();
        world.loadGenerator(w, h, tiles -> {
            tiles.fill();
            for(int x = 0; x < w; x++){
                for(int y = 0; y < h; y++) tiles.getn(x, y).setFloor(Blocks.stone.asFloor());
            }
            if(extra != null) extra.get(tiles);
        });
        state.rules.waves = true;
        state.rules.waveTimer = false;
        state.rules.canGameOver = false;
        state.rules.defaultTeam = Team.sharded;
        state.rules.waveTeam = Team.crux;
        world.tile(10, 10).setBlock(Blocks.coreShard, Team.sharded);
        logic.play();
    }

    public void map(int w, int h){
        map(w, h, null);
    }

    public void step(int ticks){
        for(int i = 0; i < ticks; i++){
            //Time.update() здесь не зовём: это делает сам logic.update(). С лишним вызовом Time.time и отложенные
            //выстрелы шли бы вдвое быстрее Time.delta, и копейщик бил бы на половине заряда
            //игровые часы идут по кадрам графики, а в стенде кадров нет - без этого они стояли бы на нуле
            if(state.isGame() && !state.isPaused()) state.tick += 1f;
            logic.update();
        }
    }

    public Building place(Block block, int x, int y, Team team){
        world.tile(x, y).setBlock(block, team);
        return world.build(x, y);
    }

    public Building turret(Block block, int x, int y, Item ammo){
        Building build = place(block, x, y, Team.sharded);
        fill(build, ammo);
        return build;
    }

    public static void fill(Building build, Item ammo){
        for(int i = 0; i < 100 && build.acceptItem(build, ammo); i++) build.handleItem(build, ammo);
    }

    public void ok(String name, boolean value, Object... info){
        StringBuilder details = new StringBuilder();
        for(Object o : info) details.append(' ').append(o);
        if(value){
            passed++;
            Log.info("[RAMPANTTEST] ok   " + name + details);
        }else{
            failed++;
            Log.info("[RAMPANTTEST] FAIL " + name + details);
        }
    }
}
