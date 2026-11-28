package enginetest;

import arc.*;
import arc.func.*;
import arc.struct.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.*;
import rampant.*;
import rampant.logic.*;

import static mindustry.Vars.*;

/** Шоковые мины: подорвавшись, враг запоминает кусок поля и обходит его, а сквозь сплошное всё равно идёт. */
public class MineTests{
    private static final float health = 100000f;

    private final Rig rig;
    private final Brain brain;
    private final SquadTests squads;
    private final Seq<Building> placed = new Seq<>();

    public MineTests(Rig rig){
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
            around();
            hovering();
            ownMines();
            sealed();
            forgetting();
        }finally{
            brain.routes.setExecutor(null);
            Core.settings.put(Brain.setEnabled, true);
        }
    }

    private void begin(Tactic upTo, Cons<Tiles> extra){
        rig.map(150, 40, extra);
        placed.clear();
        squads.core();
        squads.unlock(upTo);
    }

    /** Полоса мин x0..x0+1, y0..y1. Прочные, чтобы за прогон не кончились. */
    private void field(Team team, int x0, int y0, int y1){
        for(int x = x0; x <= x0 + 1; x++){
            for(int y = y0; y <= y1; y++){
                Building mine = rig.place(Blocks.shockMine, x, y, team);
                mine.maxHealth = mine.health = 1e9f;
                placed.add(mine);
            }
        }
    }

    private static class Result{
        float damage;
        int arrived, onMine, finish = -1;

        @Override
        public String toString(){
            return "damage=" + (int)damage + " onMine=" + onMine + " arrived=" + arrived + " finish=" + finish;
        }
    }

    /** Юниты идут друг за другом к ядру через полосу мин. */
    private Result march(UnitType type, int count, int limit){
        Seq<Unit> units = new Seq<>();
        for(int i = 0; i < count; i++){
            Unit unit = squads.spawn(type, 96 + i * 7, 10);
            unit.maxHealth = unit.health = health;
            units.add(unit);
        }
        Result result = new Result();
        IntSet done = new IntSet();
        for(int t = 0; t < limit && done.size < units.size; t++){
            squads.tick();
            for(Unit unit : units){
                if(unit.x < 40 * tilesize) done.add(unit.id);
                Building under = unit.tileOn() == null ? null : unit.tileOn().build;
                if(under != null && under.block == Blocks.shockMine && under.team != unit.team) result.onMine++;
            }
            if(done.size == units.size) result.finish = t;
        }
        result.arrived = done.size;
        for(Unit unit : units) result.damage += health - unit.health;
        return result;
    }

    private int[] learned(){
        return brain.mines.spots(Team.crux);
    }

    private void around(){
        begin(Tactic.groundAvoid, null);
        field(Team.sharded, 70, 4, 18);
        march(UnitTypes.dagger, 8, 3600);
        Result plain = march(UnitTypes.dagger, 8, 3600);
        int before = learned().length;

        begin(Tactic.mines, null);
        field(Team.sharded, 70, 4, 18);
        Result first = march(UnitTypes.dagger, 8, 3600);
        Result smart = march(UnitTypes.dagger, 8, 3600);
        int[] known = learned();

        rig.ok("без тактики и вторая волна идёт прямо по минам, ничего не запоминая", plain.arrived == 8
            && plain.onMine > 100 && plain.damage > 200f && before == 0, plain, before);
        boolean onlyMines = true;
        for(int index : known){
            Tile tile = world.tiles.geti(index);
            onlyMines &= tile.block() == Blocks.shockMine;
        }
        rig.ok("с тактикой запоминают мины, и только мины", known.length >= 4 && onlyMines, known.length);
        rig.ok("уже первая волна подрывается меньше: поле изучают по кускам", first.arrived == 8
            && first.damage < plain.damage * 0.85f, plain, "|", first);
        rig.ok("а следующая обходит изученное: урона и шагов по минам почти нет", smart.arrived == 8
            && smart.damage < plain.damage * 0.2f && smart.onMine < plain.onMine * 0.2f, plain, "|", smart);

        //отдельная мина в стороне от всех дорог остаётся тайной
        Building far = rig.place(Blocks.shockMine, 70, 34, Team.sharded);
        squads.ticks(30);
        rig.ok("о минах, мимо которых не проходили, не знают", !brain.mines.knows(Team.crux, far.tile.array()));
    }

    private void hovering(){
        begin(Tactic.mines, null);
        field(Team.sharded, 70, 4, 18);
        Result spider = march(UnitTypes.atrax, 3, 3600);
        rig.ok("пауки парят над минами: не задевают и не узнают о них", spider.arrived == 3
            && spider.onMine > 0 && spider.damage == 0f && learned().length == 0, spider, learned().length);
    }

    private void ownMines(){
        begin(Tactic.mines, null);
        field(Team.crux, 70, 4, 18);
        Result result = march(UnitTypes.dagger, 2, 3600);
        rig.ok("свои мины не считаются", result.arrived == 2 && result.damage == 0f && learned().length == 0,
            result, learned().length);
    }

    /** Проход в три клетки перекрыт минами целиком: деваться некуда, и это не повод встать. */
    private void sealed(){
        Cons<Tiles> corridor = tiles -> {
            for(int x = 55; x <= 85; x++){
                for(int y = 0; y < 40; y++){
                    if(y < 9 || y > 11) tiles.getn(x, y).setBlock(Blocks.stoneWall);
                }
            }
        };
        begin(Tactic.groundAvoid, corridor);
        field(Team.sharded, 70, 9, 11);
        Result plain = march(UnitTypes.dagger, 6, 3600);

        begin(Tactic.mines, corridor);
        field(Team.sharded, 70, 9, 11);
        Result smart = march(UnitTypes.dagger, 6, 3600);
        rig.ok("сквозь сплошное поле всё равно проходят без задержки", plain.arrived == 6 && smart.arrived == 6
            && learned().length == 6 && smart.finish < plain.finish * 1.2f, plain, "|", smart, learned().length);
    }

    private void forgetting(){
        begin(Tactic.mines, null);
        field(Team.sharded, 70, 4, 18);
        march(UnitTypes.dagger, 2, 3600);
        int known = learned().length;
        //мины снесли: сначала враг ещё помнит это место (их обычно отстраивают), потом забывает
        for(Building mine : placed) mine.tile.setNet(Blocks.air);
        squads.ticks(1800);
        int soon = learned().length;
        squads.ticks(2400);
        rig.ok("снесённые мины помнят с минуту, потом забывают", known > 0 && soon == known && learned().length == 0,
            known, soon, learned().length);
    }
}
