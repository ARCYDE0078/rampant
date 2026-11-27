package rampant.ai;

import mindustry.ai.*;
import mindustry.core.*;
import mindustry.gen.*;
import mindustry.world.*;

import static mindustry.Vars.*;

/** Можно ли наземному (или плавающему) юниту дойти куда-то по прямой. */
final class DirectPath{
    /** Клетки дороже этой напрямик не пересекаются: глубина, суша для корабля и всё в этом роде. */
    private static final int roughCost = 50;

    private DirectPath(){}

    static boolean passable(Unit unit, int x, int y){
        Tile tile = world.tile(x, y);
        if(tile == null || !unit.canPass(x, y)) return false;
        int cost = Pathfinder.costTypes.get(unit.type.flowfieldPathType).getCost(unit.team.id, pathfinder.get(x, y));
        return cost >= 0 && cost < roughCost;
    }

    static boolean clear(Unit unit, float x, float y){
        return !World.raycast(unit.tileX(), unit.tileY(), World.toTile(x), World.toTile(y),
            (tx, ty) -> !passable(unit, tx, ty));
    }
}
