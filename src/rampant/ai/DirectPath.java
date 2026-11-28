package rampant.ai;

import mindustry.ai.*;
import mindustry.core.*;
import mindustry.gen.*;
import mindustry.world.*;
import rampant.intel.*;

import static mindustry.Vars.*;

/** Можно ли наземному (или плавающему) юниту дойти куда-то по прямой. */
final class DirectPath{
    /** Клетки дороже этой напрямик не пересекаются: глубина, суша для корабля и всё в этом роде. */
    private static final int roughCost = 50;

    private DirectPath(){}

    static boolean passable(Mines mines, Unit unit, int x, int y){
        Tile tile = world.tile(x, y);
        if(tile == null || !unit.canPass(x, y)) return false;
        int cost = Pathfinder.costTypes.get(unit.type.flowfieldPathType).getCost(unit.team.id, pathfinder.get(x, y));
        if(cost < 0 || cost >= roughCost) return false;
        //через известную мину напрямик не идут; та, на которой уже стоишь, не в счёт
        return unit.type.hovering || (x == unit.tileX() && y == unit.tileY())
            || !mines.knows(unit.team, x + y * world.width());
    }

    static boolean clear(Mines mines, Unit unit, float x, float y){
        return !World.raycast(unit.tileX(), unit.tileY(), World.toTile(x), World.toTile(y),
            (tx, ty) -> !passable(mines, unit, tx, ty));
    }
}
