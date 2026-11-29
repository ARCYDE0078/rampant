package rampant.path;

import java.util.Arrays;

/**
 * Поле путей на клетках: для каждой клетки - стоимость дороги до ближайшей цели (алгоритм Дейкстры
 * от всех целей сразу). Чистая Java без движка, поэтому считается в своём потоке.
 * <p>
 * Правила намеренно совпадают с игровым поиском путей: цена ребра - стоимость той клетки, в которую
 * расширяемся, а юнит идёт в самую дешёвую из восьми соседних, не срезая угол стены.
 * Один экземпляр - на один поток.
 */
public final class FieldSolver{
    public static final int unreachable = Integer.MAX_VALUE;

    /** Соседи в порядке движка (Geometry.d8): чётные номера - прямые, нечётные - диагонали. */
    private static final int[] dx = {1, 1, 0, -1, -1, -1, 0, 1};
    private static final int[] dy = {0, 1, 1, 1, 0, -1, -1, -1};

    /** Двоичная куча: в старшей половине расстояние, в младшей номер клетки. */
    private long[] heap = new long[256];
    private int size;

    /**
     * @param cost        стоимость входа в клетку; отрицательная - клетка непроходима
     * @param sources     номера клеток-целей; цель принимается, даже если сама клетка непроходима
     * @param sourceDist  начальная «цена» каждой цели (не меньше 0) или null - все цели равны
     * @param diagonal    расширяться ли по диагонали (нужно для полётов; игра по земле считает по четырём сторонам)
     * @param dist        сюда пишется результат; недостижимые клетки получают {@link #unreachable}
     * @param owner       если не null - номер цели (в sources), к которой ведёт путь из клетки, или -1
     */
    public void solve(int width, int height, int[] cost, int[] sources, int sourceCount, int[] sourceDist,
                      boolean diagonal, int[] dist, int[] owner){
        solve(width, height, cost, sources, sourceCount, sourceDist, diagonal, dist, owner, null);
    }

    /** @param steps если не null - сколько шагов до цели по той самой дороге, что и {@code dist} */
    public void solve(int width, int height, int[] cost, int[] sources, int sourceCount, int[] sourceDist,
                      boolean diagonal, int[] dist, int[] owner, char[] steps){
        int length = width * height;
        Arrays.fill(dist, 0, length, unreachable);
        if(owner != null) Arrays.fill(owner, 0, length, -1);
        size = 0;

        for(int i = 0; i < sourceCount; i++){
            int node = sources[i];
            if(node < 0 || node >= length) continue;
            int start = sourceDist == null ? 0 : sourceDist[i];
            if(start >= dist[node]) continue;
            dist[node] = start;
            if(owner != null) owner[node] = i;
            if(steps != null) steps[node] = 0;
            push(start, node);
        }

        int step = diagonal ? 1 : 2;
        while(size > 0){
            long top = pop();
            int d = (int)(top >>> 32), node = (int)top;
            //устаревшая запись: клетку уже дотянули дешевле
            if(d > dist[node]) continue;

            int x = node % width, y = node / width;
            for(int k = 0; k < 8; k += step){
                int nx = x + dx[k], ny = y + dy[k];
                if(nx < 0 || ny < 0 || nx >= width || ny >= height) continue;

                int next = nx + ny * width;
                int c = cost[next];
                if(c < 0) continue;

                int edge = c;
                if((k & 1) != 0){
                    if(cost[x + ny * width] < 0 || cost[nx + y * width] < 0) continue;
                    edge = c * 99 / 70; //примерно в корень из двух раз длиннее
                }

                int through = d + edge;
                //отрицательное - переполнение на неправдоподобно длинной дороге
                if(through < 0 || through >= dist[next]) continue;
                dist[next] = through;
                if(owner != null) owner[next] = owner[node];
                if(steps != null) steps[next] = (char)Math.min(steps[node] + 1, Character.MAX_VALUE);
                push(through, next);
            }
        }
    }

    /**
     * Следующая клетка по дороге к цели - те же правила, что в игре.
     *
     * @param pass    куда юнит вообще может встать
     * @param avoid   карта занятости игры (обход толпы) или null
     * @param avoidId номер юнита для обхода толпы
     * @return номер соседней клетки; номер самой клетки, если идти некуда; -1, если отсюда цели не достичь
     */
    public static int next(int width, int height, boolean[] pass, int[] dist, int x, int y, int[] avoid, int avoidId){
        return next(width, height, pass, null, dist, x, y, avoid, avoidId);
    }

    /**
     * То же, но с глубиной на карте.
     *
     * @param hazard проходимые, но гиблые клетки (глубокая вода) или null
     */
    public static int next(int width, int height, boolean[] pass, boolean[] hazard, int[] dist, int x, int y,
                           int[] avoid, int avoidId){
        if(x < 0 || y < 0 || x >= width || y >= height) return -1;
        int current = x + y * width;
        int value = dist[current];
        if(value == unreachable) return -1;

        int best = current, bestValue = unreachable;
        for(int k = 0; k < 8; k++){
            int nx = x + dx[k], ny = y + dy[k];
            if(nx < 0 || ny < 0 || nx >= width || ny >= height) continue;

            int n = nx + ny * width;
            int d = dist[n];
            if(d >= value || d >= bestValue) continue;
            if(avoid != null && avoid[n] > Integer.MAX_VALUE - avoidId) continue;
            if(pass != null && !pass[n]) continue;
            if(pass != null && (k & 1) != 0){
                if(!pass[nx + y * width] || !pass[x + ny * width]) continue;
                //мимо глубины наискосок не ходим: юнит с края клетки задел бы воду. Игра такой угол
                //не запрещает, но тупика тут не будет - наземное поле считается по прямым соседям
                if(hazard != null && !hazard[current] && !hazard[n]
                    && (hazard[nx + y * width] || hazard[x + ny * width])) continue;
            }

            best = n;
            bestValue = d;
        }
        return best;
    }

    /**
     * Помечает дорогу от клетки start до цели вместе с полосой шириной radius по обе стороны.
     * Останавливается, дойдя до уже пройденной дороги.
     *
     * @param walked клетки самой дороги (без полосы); общий для всех стартов одного поля
     * @param corridor полоса вокруг дорог
     * @param path   если не null - сюда пишется сама дорога
     * @return длина записанной в path дороги
     */
    public static int trace(int width, int height, boolean[] pass, boolean[] hazard, int[] dist, int start,
                            boolean[] walked, boolean[] corridor, int radius, int[] path){
        if(start < 0 || start >= width * height) return 0;
        int node = start, count = 0;
        int limit = width * height;

        for(int steps = 0; steps < limit; steps++){
            if(path != null && count < path.length) path[count++] = node;
            if(walked[node]) break;
            walked[node] = true;

            int x = node % width, y = node / width;
            for(int cy = Math.max(0, y - radius); cy <= Math.min(height - 1, y + radius); cy++){
                for(int cx = Math.max(0, x - radius); cx <= Math.min(width - 1, x + radius); cx++){
                    corridor[cx + cy * width] = true;
                }
            }

            if(dist[node] == 0) break;
            int next = next(width, height, pass, hazard, dist, x, y, null, 0);
            if(next < 0 || next == node) break;
            node = next;
        }
        return count;
    }

    private void push(int distance, int node){
        if(size == heap.length) heap = Arrays.copyOf(heap, size * 2);
        long value = (long)distance << 32 | node;
        int i = size++;
        while(i > 0){
            int parent = (i - 1) >> 1;
            if(heap[parent] <= value) break;
            heap[i] = heap[parent];
            i = parent;
        }
        heap[i] = value;
    }

    private long pop(){
        long result = heap[0];
        long last = heap[--size];
        int i = 0;
        while(true){
            int child = i * 2 + 1;
            if(child >= size) break;
            if(child + 1 < size && heap[child + 1] < heap[child]) child++;
            if(heap[child] >= last) break;
            heap[i] = heap[child];
            i = child;
        }
        if(size > 0) heap[i] = last;
        return result;
    }
}
