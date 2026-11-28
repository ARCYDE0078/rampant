package rampant.path;

import java.util.Arrays;

/**
 * Собирает поле маршрутов: стоимость клеток из игры плюс штраф за огонь плюс скидка на уже выбранную
 * дорогу. Чистая Java; один экземпляр - на один поток (держит черновые массивы).
 */
public final class RouteBuilder{
    /**
     * Скидка на прежнюю дорогу: новая должна быть хотя бы на 1/8 дешевле, чтобы враг на неё перешёл.
     * Без этого две почти равные дороги сменяли бы друг друга каждый пересчёт, и толпа металась бы.
     */
    public static final int commitNumerator = 7, commitDenominator = 8;
    /** На сколько клеток в стороны от дороги распространяется скидка. */
    public static final int groundCorridor = 2, airCorridor = 1;
    /** Игровая цена, начиная с которой клетка наземному юниту гибельна: столько игра берёт за глубину. */
    private static final int deepCost = 6000;
    private static final int maxPaths = 48;

    private final FieldSolver solver = new FieldSolver();
    private int[] cost = new int[0], pathBuffer = new int[0];

    /** Всё, что нужно для постройки одного поля. */
    public static final class Input{
        public int width, height;
        /** Игровая стоимость клеток, меньше 0 - непроходима; null - везде 1 (воздух). */
        public int[] base;
        /** Клетки с игровой стоимостью не меньше этой для юнита непроходимы, хотя поле через них строится (корабли и суша). 0 - нет порога. */
        public int passLimit;
        /** Штраф за огонь по крупным клеткам, уже умноженный на {@link ThreatCost#scale}. */
        public int[] penalty;
        public int penaltyWidth;
        /** Сколько клеток поля приходится на одну клетку штрафа по каждой оси. */
        public int penaltyCell = 1;
        /** Отдельные гиблые клетки (разведанные мины) и добавка за каждую; null - таких нет. */
        public int[] spots;
        public int spotPenalty;
        public int[] sources;
        public int sourceCount;
        /** Начальная цена целей или null. */
        public int[] sourceDist;
        /** Метки целей или null. */
        public int[] goals;
        public boolean diagonal, wantOwner;
        /** Откуда пойдут юниты: от этих клеток прокладываются дороги, получающие скидку в следующий раз. */
        public int[] starts;
        public int startCount;
        public int corridorRadius;
    }

    public RouteField build(Input in, RouteField previous){
        int width = in.width, height = in.height, length = width * height;
        if(cost.length != length){
            cost = new int[length];
            pathBuffer = new int[length];
        }

        boolean[] keep = previous != null && previous.width == width && previous.height == height ? previous.corridor : null;
        //в воздухе (base == null) нет ни стен, ни запретных клеток
        boolean[] pass = in.base == null ? null : new boolean[length];
        //заводится, только если такие клетки на карте есть
        boolean[] hazard = null;

        for(int y = 0; y < height; y++){
            int row = y * width;
            int penaltyRow = (y / in.penaltyCell) * in.penaltyWidth;
            for(int x = 0; x < width; x++){
                int i = row + x;
                int base = in.base == null ? 1 : in.base[i];
                if(base < 0){
                    cost[i] = -1;
                    continue;
                }

                if(pass != null) pass[i] = in.passLimit <= 0 || base < in.passLimit;
                //кораблям (passLimit) туда и так нельзя, а для них самих глубина - родная вода
                if(pass != null && in.passLimit <= 0 && base >= deepCost){
                    if(hazard == null) hazard = new boolean[length];
                    hazard[i] = true;
                }

                int value = base * ThreatCost.scale + in.penalty[penaltyRow + x / in.penaltyCell];
                if(keep != null && keep[i]) value = Math.max(1, value * commitNumerator / commitDenominator);
                cost[i] = value;
            }
        }

        if(in.spots != null){
            for(int i : in.spots){
                if(i < 0 || i >= length || cost[i] < 0) continue;
                cost[i] += in.spotPenalty;
                //как и мимо глубины, мимо такой клетки наискосок не ходят: задел бы её краем
                if(pass != null){
                    if(hazard == null) hazard = new boolean[length];
                    hazard[i] = true;
                }
            }
        }

        int[] dist = new int[length];
        int[] owner = in.wantOwner ? new int[length] : null;
        solver.solve(width, height, cost, in.sources, in.sourceCount, in.sourceDist, in.diagonal, dist, owner);

        boolean[] walked = new boolean[length], corridor = new boolean[length];
        int[][] paths = new int[maxPaths][];
        int pathCount = 0;
        for(int i = 0; i < in.startCount; i++){
            int start = in.starts[i];
            if(start < 0 || start >= length || walked[start] || dist[start] == FieldSolver.unreachable) continue;
            int count = FieldSolver.trace(width, height, pass, hazard, dist, start, walked, corridor, in.corridorRadius, pathBuffer);
            if(pathCount < maxPaths && count > 1) paths[pathCount++] = Arrays.copyOf(pathBuffer, count);
        }

        int[] goals = in.goals == null ? null : Arrays.copyOf(in.goals, in.sourceCount);
        return new RouteField(width, height, dist, pass, hazard, owner, goals, corridor, Arrays.copyOf(paths, pathCount));
    }
}
