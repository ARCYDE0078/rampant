package enginetest;

import arc.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.entities.units.*;
import mindustry.type.*;
import rampant.*;
import rampant.ai.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Общий пролом: стоящие рядом ломают одну постройку и пробивают линию, а не стачивают её всю. */
public class BreachTests{
    private static final int wallX = 60, mapW = 150, mapH = 70;
    private static final float wallHealth = 600f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;

    public BreachTests(Rig rig){
        this.rig = rig;
        brain = rig.brain;
        squads = new SquadTests(rig);
    }

    public void run(){
        Core.settings.put(Brain.setEnabled, true);
        Core.settings.put(Brain.setRecon, false);
        Core.settings.put(Experience.setDebugXp, -1);
        brain.routes.setExecutor(Runnable::run);
        try{
            Result plain = line(Tactic.support, UnitTypes.dagger, 6, 1);
            Result focused = line(Tactic.breach, UnitTypes.dagger, 6, 1);
            rig.ok("без тактики урон размазан по стене", plain.share < 0.6f && plain.together == 0, plain);
            rig.ok("с тактикой почти все бьют в одно место", focused.together >= 4, focused);
            rig.ok("и до первой дыры почти весь урон идёт в одно место", focused.share >= 0.8f
                && focused.touched < plain.touched, focused);
            rig.ok("первая стена падает заметно раньше", focused.firstFall >= 0
                && (plain.firstFall < 0 || focused.firstFall + 100 < plain.firstFall), plain, "|", focused);
            rig.ok("и в дыру проходят раньше", focused.through >= 0
                && (plain.through < 0 || focused.through < plain.through), plain, "|", focused);

            Result deepPlain = line(Tactic.support, UnitTypes.dagger, 6, 3);
            Result deep = line(Tactic.breach, UnitTypes.dagger, 6, 3);
            rig.ok("в три ряда: брешь идёт вглубь, а не вширь", deep.through >= 0 && deep.rows <= 3, deep);
            rig.ok("и пробивается быстрее, чем без тактики",
                deepPlain.through < 0 || deep.through < deepPlain.through, deepPlain, "|", deep);

            Result mixed = line(Tactic.breach, UnitTypes.fortress, 4, 2);
            rig.ok("крепости с большей дальностью тоже сходятся на одной стене и проходят",
                mixed.together >= 3 && mixed.through >= 0, mixed);

            enemyFirst();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    private static class Result{
        /** Задето стен к первой дыре; самое большое число юнитов с общей целью разом. */
        int touched, together;
        /** Доля урона к первой дыре, пришедшаяся на три соседние по высоте клетки. */
        float share;
        /** Тик, когда упала первая стена и когда первый юнит прошёл линию; рядов, где есть разрушения. */
        int firstFall = -1, through = -1, rows;

        @Override
        public String toString(){
            return "touched=" + touched + " share=" + (int)(share * 100) + "% together=" + together + " firstFall=" + firstFall
                + " through=" + through + " rows=" + rows;
        }
    }

    /** Стены во всю высоту карты (обхода нет), depth рядов в глубину. */
    private Seq<Building> walls(int depth){
        rig.map(mapW, mapH);
        squads.core();
        Seq<Building> walls = new Seq<>();
        for(int x = wallX; x > wallX - depth; x--){
            for(int y = 0; y < mapH; y++){
                Building wall = rig.place(Blocks.copperWall, x, y, Team.sharded);
                wall.maxHealth = wall.health = wallHealth;
                walls.add(wall);
            }
        }
        return walls;
    }

    private Result line(Tactic upTo, UnitType type, int count, int depth){
        Seq<Building> walls = walls(depth);
        squads.unlock(upTo);
        Seq<Unit> units = new Seq<>();
        //растянуты вдоль стены клеток на пятнадцать
        for(int i = 0; i < count; i++){
            units.add(squads.spawn(type, 72 + (i % 2) * 3, 35 - 7 + i * 14 / Math.max(count - 1, 1)));
        }

        Result result = new Result();
        IntSet rows = new IntSet();
        ObjectIntMap<Building> aims = new ObjectIntMap<>();
        for(int t = 0; t < 3600 && result.through < 0; t++){
            squads.tick();

            aims.clear();
            for(Unit unit : units){
                if(unit.controller() instanceof RampantGroundAI g && g.breachTarget() != null){
                    aims.increment(g.breachTarget());
                }
                if(unit.x < (wallX - depth) * tilesize && result.through < 0) result.through = t;
            }
            for(var entry : aims) result.together = Math.max(result.together, entry.value);

            int touched = 0;
            for(Building wall : walls){
                boolean fallen = !wall.isValid();
                if(fallen || wall.health < wall.maxHealth) touched++;
                if(fallen) rows.add(wall.tileY());
            }
            if(rows.size > 0 && result.firstFall < 0){
                result.firstFall = t;
                result.touched = touched;
                result.share = share(walls);
            }
        }
        if(result.firstFall < 0){
            for(Building wall : walls) if(wall.health < wall.maxHealth) result.touched++;
        }
        result.rows = rows.size;
        return result;
    }

    private static float share(Seq<Building> walls){
        float[] column = new float[mapH];
        float total = 0f;
        for(Building wall : walls){
            float damage = wall.isValid() ? wall.maxHealth - wall.health : wall.maxHealth;
            column[wall.tileY()] += damage;
            total += damage;
        }
        float best = 0f;
        for(int y = 0; y + 2 < mapH; y++){
            best = Math.max(best, column[y] + column[y + 1] + column[y + 2]);
        }
        return total > 0f ? best / total : 0f;
    }

    /** Вражеский юнит рядом по-прежнему важнее стены. */
    private void enemyFirst(){
        walls(1);
        squads.unlock(Tactic.breach);
        Unit dagger = squads.spawn(UnitTypes.dagger, 66, 35);
        for(int t = 0; t < 120; t++) squads.tick();
        boolean wall = dagger.controller() instanceof RampantGroundAI g && g.breachTarget() != null;
        Unit guard = UnitTypes.mace.spawn(Team.sharded, dagger.x, dagger.y + 40f);
        guard.maxHealth = guard.health = 1e9f;
        int atUnit = 0;
        for(int t = 0; t < 180; t++){
            guard.set(dagger.x, dagger.y + 40f);
            squads.tick();
            for(WeaponMount mount : dagger.mounts) if(mount.target == guard) atUnit++;
        }
        rig.ok("у стены юнит берётся за пролом", wall);
        rig.ok("а появился враг рядом - стреляет по нему", atUnit > 150, atUnit);
    }
}
