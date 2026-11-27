package rampant.squad;

import rampant.intel.*;
import rampant.path.*;

/**
 * Куда отступать: небольшое поле дорог в окне вокруг отряда, все цели которого - безопасные места.
 * Каждый юнит сам спускается по нему к ближайшему подходящему, обходя стены. Чистая Java.
 * <p>
 * Клетки окна - либо тайлы (по земле), либо крупные клетки разведки (по воздуху).
 */
public final class Refuge{
    private final RouteField field;
    /** Угол окна в клетках своей сетки. */
    private final int originX, originY;
    private final boolean coarse;
    /** Начальная цена безопасной клетки или -1: чем меньше, тем охотнее туда идут. */
    private final int[] goal;
    private float spotX, spotY;

    private Refuge(RouteField field, int originX, int originY, boolean coarse, int[] goal){
        this.field = field;
        this.originX = originX;
        this.originY = originY;
        this.coarse = coarse;
        this.goal = goal;
    }

    /**
     * @param base      стоимости клеток окна (меньше 0 - стена) или null для полёта
     * @param passLimit см. {@link RouteBuilder.Input#passLimit}
     * @param penalty   штраф за огонь по каждой клетке окна
     * @param goal      начальная цена каждой безопасной клетки, у остальных -1
     * @return null, если в окне нет ни одной безопасной клетки
     */
    public static Refuge build(RouteBuilder builder, int originX, int originY, boolean coarse, int width, int height,
                               int[] base, int passLimit, int[] penalty, int[] goal){
        int count = 0;
        for(int cost : goal){
            if(cost >= 0) count++;
        }
        if(count == 0) return null;

        int[] sources = new int[count], sourceDist = new int[count];
        for(int i = 0, n = 0; i < goal.length; i++){
            if(goal[i] < 0) continue;
            sources[n] = i;
            sourceDist[n++] = goal[i];
        }

        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = width;
        in.height = height;
        in.base = base;
        in.passLimit = passLimit;
        in.penalty = penalty;
        in.penaltyWidth = width;
        in.sources = sources;
        in.sourceCount = count;
        in.sourceDist = sourceDist;
        in.diagonal = base == null;
        return new Refuge(builder.build(in, null), originX, originY, coarse, goal);
    }

    private float step(){
        return coarse ? IntelGrid.cellSize : 8f;
    }

    /** Номер клетки окна под мировой точкой или -1, если точка вне окна. */
    private int node(float x, float y){
        //тайл (x, y) имеет центр в мире (x*8, y*8), и обе сетки сдвинуты на полтайла
        int cx = (int)Math.floor((x + 4f) / step()) - originX, cy = (int)Math.floor((y + 4f) / step()) - originY;
        return cx < 0 || cy < 0 || cx >= field.width || cy >= field.height ? -1 : cx + cy * field.width;
    }

    private float worldX(int node){
        int cell = originX + node % field.width;
        return coarse ? IntelGrid.center(cell) : cell * 8f;
    }

    private float worldY(int node){
        int cell = originY + node / field.width;
        return coarse ? IntelGrid.center(cell) : cell * 8f;
    }

    private int nextNode(int node){
        return field.next(node % field.width, node / field.width);
    }

    /** Есть ли отсюда дорога в безопасное место. */
    public boolean reachable(float x, float y){
        int node = node(x, y);
        return node >= 0 && field.dist[node] != FieldSolver.unreachable;
    }

    /** Стоим ли там, откуда идти уже некуда: место безопасно, и лучше поблизости нет. */
    public boolean arrived(float x, float y){
        int node = node(x, y);
        if(node < 0 || goal[node] < 0) return false;
        int next = nextNode(node);
        return next == node;
    }

    /**
     * Куда сделать шаг.
     *
     * @param out сюда пишется мировая точка следующей клетки
     * @return false - отсюда дороги нет
     */
    public boolean next(float x, float y, float[] out){
        int node = node(x, y);
        if(node < 0) return false;
        int next = nextNode(node);
        if(next < 0) return false;
        out[0] = worldX(next);
        out[1] = worldY(next);
        return true;
    }

    /** Запоминает, куда выведет дорога из этой точки. @return false - дороги нет */
    public boolean trace(float x, float y){
        int node = node(x, y);
        if(node < 0 || field.dist[node] == FieldSolver.unreachable) return false;
        for(int steps = 0; steps < goal.length; steps++){
            int next = nextNode(node);
            if(next < 0 || next == node) break;
            node = next;
        }
        spotX = worldX(node);
        spotY = worldY(node);
        return true;
    }

    public float spotX(){
        return spotX;
    }

    public float spotY(){
        return spotY;
    }
}
