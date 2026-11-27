package rampant.path;

/**
 * Готовое поле маршрутов. После постройки не меняется, поэтому его можно считать в одном потоке,
 * а читать в другом.
 */
public final class RouteField{
    public final int width, height;
    /** Стоимость дороги до ближайшей цели; {@link FieldSolver#unreachable} - дороги нет. */
    public final int[] dist;
    /** Куда юнит может встать; null - везде (воздух). */
    public final boolean[] pass;
    /** Номер цели, к которой ведёт дорога из клетки; null, если не запрашивали. */
    public final int[] owner;
    /** Произвольные метки целей в том же порядке, что и сами цели (например, позиции построек). */
    public final int[] goals;
    /** Полоса вдоль выбранных дорог: в следующий раз они получат скидку. */
    final boolean[] corridor;
    /** Сами дороги от стартовых клеток - для показа на экране. */
    public final int[][] paths;

    RouteField(int width, int height, int[] dist, boolean[] pass, int[] owner, int[] goals, boolean[] corridor, int[][] paths){
        this.width = width;
        this.height = height;
        this.dist = dist;
        this.pass = pass;
        this.owner = owner;
        this.goals = goals;
        this.corridor = corridor;
        this.paths = paths;
    }

    /** Следующая клетка по дороге; см. {@link FieldSolver#next}. */
    public int next(int x, int y, int[] avoid, int avoidId){
        return FieldSolver.next(width, height, pass, dist, x, y, avoid, avoidId);
    }

    public int next(int x, int y){
        return next(x, y, null, 0);
    }

    public boolean onCorridor(int node){
        return corridor[node];
    }

    /** Дорога из клетки до цели (или тупика), не длиннее out. @return сколько клеток записано */
    public int trace(int start, int[] out){
        int count = 0, node = start;
        while(count < out.length){
            out[count++] = node;
            int next = next(node % width, node / width);
            if(next < 0 || next == node) break;
            node = next;
        }
        return count;
    }
}
