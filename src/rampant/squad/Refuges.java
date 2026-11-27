package rampant.squad;

import arc.util.*;
import mindustry.ai.*;
import mindustry.core.*;
import rampant.intel.*;
import rampant.path.*;

import static mindustry.Vars.*;

/** Снимает с игры окно вокруг отряда и строит по нему {@link Refuge}. Только в игровом потоке. */
final class Refuges{
    /** Размер окна в стороны от отряда: по земле в тайлах, по воздуху в крупных клетках разведки. */
    private static final int groundRadius = 48, airRadius = 20;
    /** Ради своих турелей согласны бежать примерно на столько тайлов дальше. */
    private static final int coverTiles = 24;
    /** В тайлы дороже этого (глубокая вода и подобное) прятаться не бегут. */
    private static final int restLimit = 50;

    /** Свой строитель: у потока расчёта маршрутов черновики отдельные. */
    private final RouteBuilder builder = new RouteBuilder();

    /**
     * @param againstAir от кого прячемся: от этого зависит, какие свои турели считать прикрытием
     * @return null, если поблизости нет ни одного безопасного места
     */
    @Nullable Refuge find(Intel intel, Squad squad, boolean againstAir){
        return squad.flying() ? air(intel, squad, againstAir) : ground(intel, squad, againstAir);
    }

    private @Nullable Refuge ground(Intel intel, Squad squad, boolean againstAir){
        IntelGrid grid = intel.grid;
        int tx = World.toTile(squad.x), ty = World.toTile(squad.y);
        int x0 = Math.max(0, tx - groundRadius), y0 = Math.max(0, ty - groundRadius);
        int width = Math.min(world.width(), tx + groundRadius + 1) - x0;
        int height = Math.min(world.height(), ty + groundRadius + 1) - y0;
        if(width <= 0 || height <= 0) return null;

        int[] base = new int[width * height], penalty = new int[width * height], goal = new int[width * height];
        Pathfinder.PathCost cost = Pathfinder.costTypes.get(squad.kind);
        //то же условие, что у дорог: корабли не ходят по суше
        int passLimit = squad.kind == Pathfinder.costNaval ? 6000 : 0;
        float[] cover = againstAir ? grid.coverAir : grid.coverGround;

        for(int y = 0; y < height; y++){
            for(int x = 0; x < width; x++){
                int i = x + y * width;
                int cx = (x0 + x) / IntelGrid.cellTiles, cy = (y0 + y) / IntelGrid.cellTiles, cell = cx + cy * grid.width;
                int value = cost.getCost(squad.team.id, pathfinder.get(x0 + x, y0 + y));
                base[i] = value;
                penalty[i] = ThreatCost.penalty(grid.routeGround[cell], squad.toughness, ThreatCost.groundMax)
                    + ThreatCost.penalty(grid.mobileGround[cell], squad.toughness, ThreatCost.groundMax);
                boolean rest = value >= 0 && value <= restLimit && (passLimit <= 0 || value < passLimit);
                goal[i] = rest && quiet(grid, grid.routeGround, grid.mobileGround, cx, cy)
                    ? (cover[cell] > 0f ? 0 : coverTiles * ThreatCost.scale) : -1;
            }
        }
        return Refuge.build(builder, x0, y0, false, width, height, base, passLimit, penalty, goal);
    }

    private @Nullable Refuge air(Intel intel, Squad squad, boolean againstAir){
        IntelGrid grid = intel.grid;
        int cx = grid.cellX(squad.x), cy = grid.cellY(squad.y);
        int x0 = Math.max(0, cx - airRadius), y0 = Math.max(0, cy - airRadius);
        int width = Math.min(grid.width, cx + airRadius + 1) - x0;
        int height = Math.min(grid.height, cy + airRadius + 1) - y0;

        int[] penalty = new int[width * height], goal = new int[width * height];
        float[] cover = againstAir ? grid.coverAir : grid.coverGround;
        for(int y = 0; y < height; y++){
            for(int x = 0; x < width; x++){
                int i = x + y * width, cell = x0 + x + (y0 + y) * grid.width;
                penalty[i] = ThreatCost.penalty(grid.routeAir[cell], squad.toughness, ThreatCost.airMax)
                    + ThreatCost.penalty(grid.mobileAir[cell], squad.toughness, ThreatCost.airMax);
                goal[i] = quiet(grid, grid.routeAir, grid.mobileAir, x0 + x, y0 + y)
                    ? (cover[cell] > 0f ? 0 : coverTiles / IntelGrid.cellTiles * ThreatCost.scale) : -1;
            }
        }
        return Refuge.build(builder, x0, y0, true, width, height, null, 0, penalty, goal);
    }

    /** Не достаёт ли огонь ни эту крупную клетку, ни соседние: вставать у самой границы бессмысленно. */
    private static boolean quiet(IntelGrid grid, float[] turrets, float[] units, int cx, int cy){
        int x1 = Math.min(grid.width - 1, cx + 1), y1 = Math.min(grid.height - 1, cy + 1);
        for(int y = Math.max(0, cy - 1); y <= y1; y++){
            for(int x = Math.max(0, cx - 1); x <= x1; x++){
                int i = x + y * grid.width;
                if(turrets[i] > 0f || units[i] > 0f) return false;
            }
        }
        return true;
    }
}
