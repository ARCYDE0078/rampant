import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;

import java.util.*;

/** Проверки частей на чистой Java. Запуск: devtest/unit.sh */
public class UnitTests{
    private static int passed, failed;

    public static void main(String[] args){
        learning();
        grid();
        tactics();
        extraTests();
        SquadUnitTests.run();
        RetreatUnitTests.run();
        KiteUnitTests.run();
        VolleyUnitTests.run();
        ShieldUnitTests.run();
        PowerUnitTests.run();
        CombinedUnitTests.run();
        DodgeUnitTests.run();
        FlightUnitTests.run();
        TransportUnitTests.run();
        PincerUnitTests.run();
        SpreadUnitTests.run();
        RaidUnitTests.run();
        BaitUnitTests.run();
        HuntUnitTests.run();
        RotationUnitTests.run();
        AirdropUnitTests.run();
        GuardUnitTests.run();
        HopUnitTests.run();
        FireUnitTests.run();
        TeaseUnitTests.run();
        VanguardUnitTests.run();
        PerimeterUnitTests.run();
        CutUnitTests.run();
        MidlineUnitTests.run();
        BrainUnitTests.run();
        System.out.println("ИТОГ: " + passed + " прошло, " + failed + " упало");
        if(failed > 0) System.exit(1);
    }

    private static void extraTests(){
        solverAgainstNaive();
        solverRules();
        threatCost();
        smoothing();
        builder();
        mineSpots();
        hysteresis();
        shore();
        naval();
    }

    private static final int[] nx8 = {1, 1, 0, -1, -1, -1, 0, 1}, ny8 = {0, 1, 1, 1, 0, -1, -1, -1};

    /** Тот же ответ самым тупым способом: расслаблять все рёбра, пока что-то меняется. */
    private static int[] naive(int w, int h, int[] cost, int[] sources, int[] sourceDist, boolean diagonal){
        int[] dist = new int[w * h];
        Arrays.fill(dist, FieldSolver.unreachable);
        for(int i = 0; i < sources.length; i++){
            dist[sources[i]] = Math.min(dist[sources[i]], sourceDist == null ? 0 : sourceDist[i]);
        }
        boolean changed = true;
        while(changed){
            changed = false;
            for(int node = 0; node < w * h; node++){
                if(dist[node] == FieldSolver.unreachable) continue;
                int x = node % w, y = node / w;
                for(int k = 0; k < 8; k += diagonal ? 1 : 2){
                    int ax = x + nx8[k], ay = y + ny8[k];
                    if(ax < 0 || ay < 0 || ax >= w || ay >= h) continue;
                    int next = ax + ay * w, c = cost[next];
                    if(c < 0) continue;
                    if((k & 1) != 0){
                        if(cost[x + ay * w] < 0 || cost[ax + y * w] < 0) continue;
                        c = c * 99 / 70;
                    }
                    if(dist[node] + c < dist[next]){
                        dist[next] = dist[node] + c;
                        changed = true;
                    }
                }
            }
        }
        return dist;
    }

    private static void solverAgainstNaive(){
        Random random = new Random(7);
        FieldSolver solver = new FieldSolver();
        boolean same = true, walks = true, owners = true;
        for(int trial = 0; trial < 60; trial++){
            int w = 5 + random.nextInt(30), h = 5 + random.nextInt(20);
            int[] cost = new int[w * h];
            boolean[] pass = new boolean[w * h];
            for(int i = 0; i < cost.length; i++){
                cost[i] = random.nextInt(100) < 25 ? -1 : 1 + random.nextInt(40);
                pass[i] = cost[i] >= 0;
            }
            boolean diagonal = trial % 2 == 0;
            int[] sources = new int[1 + random.nextInt(4)];
            int[] start = trial % 3 == 0 ? new int[sources.length] : null;
            for(int i = 0; i < sources.length; i++){
                sources[i] = random.nextInt(w * h);
                cost[sources[i]] = 1;
                pass[sources[i]] = true;
                if(start != null) start[i] = random.nextInt(100);
            }

            int[] dist = new int[w * h], owner = new int[w * h];
            solver.solve(w, h, cost, sources, sources.length, start, diagonal, dist, owner);
            if(!Arrays.equals(dist, naive(w, h, cost, sources, start, diagonal))) same = false;

            for(int from = 0; from < w * h; from++){
                if((owner[from] < 0) != (dist[from] == FieldSolver.unreachable)) owners = false;
                if(dist[from] == FieldSolver.unreachable || !pass[from]) continue;
                //от любой достижимой клетки дорога по next() кончается в цели и не заходит в стены
                int node = from, steps = 0;
                while(steps++ <= w * h){
                    int next = FieldSolver.next(w, h, pass, dist, node % w, node / w, null, 0);
                    if(next == node) break;
                    if(next < 0 || !pass[next] || dist[next] >= dist[node]){
                        walks = false;
                        break;
                    }
                    node = next;
                }
                boolean atSource = false;
                for(int s : sources) if(s == node) atSource = true;
                if(!atSource) walks = false;
            }
        }
        ok("поле совпадает с наивным расчётом на 60 случайных картах", same);
        ok("дорога из любой клетки доходит до цели и не идёт сквозь стены", walks);
        ok("владелец есть ровно у достижимых клеток", owners);
    }

    private static void solverRules(){
        FieldSolver solver = new FieldSolver();
        int w = 3, h = 3;
        int[] cost = new int[9];
        boolean[] pass = new boolean[9];
        Arrays.fill(cost, 1);
        Arrays.fill(pass, true);
        cost[1] = -1; //стена в (1,0)
        pass[1] = false;
        int[] dist = new int[9];
        solver.solve(w, h, cost, new int[]{4}, 1, null, false, dist, null);
        ok("угол стены не срезается", FieldSolver.next(w, h, pass, dist, 0, 0, null, 0) == 3);

        cost[3] = -1; //и стена в (0,1): клетка (0,0) заперта
        pass[3] = false;
        solver.solve(w, h, cost, new int[]{8}, 1, null, true, dist, null);
        ok("запертая клетка: дороги нет", dist[0] == FieldSolver.unreachable
            && FieldSolver.next(w, h, pass, dist, 0, 0, null, 0) == -1);
        ok("за картой: дороги нет", FieldSolver.next(w, h, pass, dist, -1, 0, null, 0) == -1
            && FieldSolver.next(w, h, pass, dist, 0, 3, null, 0) == -1);

        Arrays.fill(cost, 1);
        Arrays.fill(pass, true);
        solver.solve(w, h, cost, new int[]{2}, 1, null, false, dist, null);
        int free = FieldSolver.next(w, h, pass, dist, 0, 0, null, 0);
        int[] crowd = new int[9];
        crowd[free] = Integer.MAX_VALUE - 1; //клетку занял юнит с номером меньше нашего
        int around = FieldSolver.next(w, h, pass, dist, 0, 0, crowd, 5);
        ok("занятую толпой клетку обходит", around != free);

        //большой штраф у цели: ближняя, но простреливаемая проигрывает дальней свободной
        int[] line = new int[10], lineDist = new int[10], lineOwner = new int[10];
        Arrays.fill(line, 8);
        solver.solve(10, 1, line, new int[]{0, 9}, 2, new int[]{400, 0}, false, lineDist, lineOwner);
        ok("начальная цена цели отваживает от неё", lineOwner[1] == 1);
        solver.solve(10, 1, line, new int[]{0, 9}, 2, null, false, lineDist, lineOwner);
        ok("без неё выбирается ближняя цель", lineOwner[1] == 0 && lineOwner[8] == 1);

        int[] open = new int[100], openDist = new int[100];
        Arrays.fill(open, 70);
        solver.solve(10, 10, open, new int[]{0}, 1, null, true, openDist, null);
        ok("диагональ дороже прямой в 99/70", openDist[11] == 99 && openDist[99] == 9 * 99);

        int[] huge = new int[6], hugeDist = new int[6];
        Arrays.fill(huge, 1_500_000_000);
        solver.solve(6, 1, huge, new int[]{0}, 1, null, false, hugeDist, null);
        boolean noNegative = true;
        for(int d : hugeDist) if(d < 0) noNegative = false;
        ok("переполнение не даёт отрицательных расстояний", noNegative);
    }

    private static void threatCost(){
        ok("живучесть по классам", ThreatCost.toughness(150) == ThreatCost.light
            && ThreatCost.toughness(900) == ThreatCost.medium && ThreatCost.toughness(9000) == ThreatCost.heavy);
        ok("без огня штрафа нет", ThreatCost.penalty(0f, 0, 20f) == 0 && ThreatCost.penalty(-5f, 0, 20f) == 0
            && ThreatCost.penalty(Float.NaN, 0, 20f) == 0);
        boolean grows = true;
        int last = 0;
        for(float dps = 1f; dps < 100000f; dps *= 2f){
            int p = ThreatCost.penalty(dps, ThreatCost.light, ThreatCost.groundMax);
            if(p < last || p > ThreatCost.groundMax * ThreatCost.scale) grows = false;
            last = p;
        }
        ok("штраф растёт с уроном и упирается в потолок", grows && last == 160);
        ok("мелочь боится того же огня сильнее гиганта",
            ThreatCost.penalty(100f, 0, 20f) > ThreatCost.penalty(100f, 1, 20f)
            && ThreatCost.penalty(100f, 1, 20f) > ThreatCost.penalty(100f, 2, 20f));
        ok("мину мелочь обходит дальше, чем великан", ThreatCost.minePenalty(ThreatCost.light)
            > ThreatCost.minePenalty(ThreatCost.medium)
            && ThreatCost.minePenalty(ThreatCost.medium) > ThreatCost.minePenalty(ThreatCost.heavy)
            && ThreatCost.minePenalty(ThreatCost.heavy) > 0);
    }

    /** Разведанные мины: одиночную обходят, сквозь сплошную стенку из них всё равно идут. */
    private static void mineSpots(){
        int w = 12, h = 5, start = 2 * w, goal = 11 + 2 * w;
        int[] base = new int[w * h];
        Arrays.fill(base, 1);
        RouteBuilder.Input in = input(w, h, base, new int[w * h], goal, start);
        in.spots = new int[]{5 + 2 * w, -3, 99999};
        in.spotPenalty = ThreatCost.minePenalty(ThreatCost.light);
        RouteField field = new RouteBuilder().build(in, null);
        boolean around = true, cut = false;
        int[] path = field.paths[0];
        for(int i = 0; i < path.length; i++){
            if(path[i] == 5 + 2 * w) around = false;
            //наискосок мимо мины тоже не ходят
            if(i > 0){
                int ax = path[i - 1] % w, ay = path[i - 1] / w, bx = path[i] % w, by = path[i] / w;
                if(ax != bx && ay != by && (ax + ay * w == 5 + 2 * w || bx + by * w == 5 + 2 * w
                    || ax + by * w == 5 + 2 * w || bx + ay * w == 5 + 2 * w)) cut = true;
            }
        }
        ok("одиночную мину обходят, не задевая и краем", around && !cut && path[path.length - 1] == goal);

        int[] line = new int[h];
        for(int y = 0; y < h; y++) line[y] = 5 + y * w;
        in.spots = line;
        int[] through = new RouteBuilder().build(in, null).paths[0];
        ok("сквозь сплошной ряд мин всё равно идут", through.length > 0 && through[through.length - 1] == goal);
    }

    private static void smoothing(){
        float[] smooth = {0f, 100f, 100f, 1.5f};
        IntelGrid.follow(smooth, new float[]{50f, 0f, 200f, 0f}, 0.5f);
        eq("угроза появляется сразу", smooth[0], 50f);
        eq("а уходит постепенно", smooth[1], 50f);
        eq("рост - сразу до нового значения", smooth[2], 200f);
        eq("хвост меньше единицы обнуляется", smooth[3], 0f);
    }

    private static RouteBuilder.Input input(int w, int h, int[] base, int[] penalty, int source, int start){
        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = w;
        in.height = h;
        in.base = base;
        in.penalty = penalty;
        in.penaltyWidth = w;
        in.sources = new int[]{source};
        in.sourceCount = 1;
        in.starts = new int[]{start};
        in.startCount = 1;
        in.corridorRadius = RouteBuilder.groundCorridor;
        return in;
    }

    private static void builder(){
        //крупная клетка штрафа накрывает 4x4 клетки поля
        int[] penalty = new int[3 * 2];
        penalty[1] = 80;
        RouteBuilder.Input in = input(12, 8, null, penalty, 0, 11);
        in.penaltyWidth = 3;
        in.penaltyCell = 4;
        in.diagonal = true;
        in.wantOwner = true;
        in.goals = new int[]{12345, 999};
        RouteField field = new RouteBuilder().build(in, null);
        ok("метки целей - по числу целей", field.goals.length == 1 && field.goals[0] == 12345);
        ok("в воздухе клетки не запрещены", field.pass == null && field.owner[11] == 0);
        ok("дорога начинается в старте и кончается в цели", field.paths.length == 1 && field.paths[0][0] == 11
            && field.paths[0][field.paths[0].length - 1] == 0);
        boolean avoided = true;
        for(int node : field.paths[0]){
            if(node % 12 >= 4 && node % 12 < 8 && node / 12 < 4) avoided = false;
        }
        ok("дорога обходит простреливаемую крупную клетку", avoided);
        ok("вдоль дороги есть полоса скидки", field.onCorridor(11) && field.onCorridor(0));

        RouteBuilder.Input bad = input(12, 8, null, new int[96], 0, 5000);
        ok("старт за картой не роняет расчёт", new RouteBuilder().build(bad, null).paths.length == 0);
    }

    /** Две одинаковые обходные дороги вокруг толстой стены: снизу и сверху. */
    private static void hysteresis(){
        int w = 21, h = 11;
        int[] base = new int[w * h];
        Arrays.fill(base, 1);
        for(int y = 3; y <= 7; y++){
            for(int x = 3; x <= 17; x++) base[x + y * w] = -1;
        }
        int start = 5 * w, goal = 20 + 5 * w;
        RouteBuilder builder = new RouteBuilder();

        int[] topWorse = new int[w * h];
        for(int y = 8; y < h; y++) topWorse[10 + y * w] = 16;
        RouteField first = builder.build(input(w, h, base, topWorse, goal, start), null);
        ok("сначала идёт дешёвой нижней дорогой", goesBelow(first, w));

        int[] bottomSlightlyWorse = new int[w * h];
        for(int y = 0; y <= 2; y++) bottomSlightlyWorse[10 + y * w] = 10;
        ok("без прошлой дороги выбрал бы верхнюю", !goesBelow(builder.build(input(w, h, base, bottomSlightlyWorse, goal, start), null), w));
        RouteField kept = builder.build(input(w, h, base, bottomSlightlyWorse, goal, start), first);
        ok("из-за мелкой разницы дорогу не меняет", goesBelow(kept, w));

        int[] bottomMuchWorse = new int[w * h];
        for(int y = 0; y <= 2; y++) bottomMuchWorse[10 + y * w] = 150;
        ok("на заметно лучшую переходит", !goesBelow(builder.build(input(w, h, base, bottomMuchWorse, goal, start), kept), w));
    }

    private static boolean goesBelow(RouteField field, int w){
        for(int node : field.paths[0]){
            if(node % w == 10) return node / w <= 2;
        }
        throw new IllegalStateException("дорога не прошла через середину");
    }

    /** Конец насыпи: цель наискосок, а в углу между ней и юнитом глубокая вода (проходима, но дорогая). */
    private static void shore(){
        int w = 4, h = 3;
        int[] base = {
            1, 1, 6007, 6007,
            1, 1, 1, 1,
            -1, -1, -1, -1,
        };
        RouteField field = new RouteBuilder().build(input(w, h, base, new int[w * h], 0, 3 + w), null);
        ok("мимо глубины по диагонали не ходит", field.next(2, 1) == 1 + w);
        ok("а где воды в углу нет - ходит", field.next(1, 1) == 0);
        ok("из самой воды выбирается как угодно, хоть наискосок", field.next(3, 0) == 2 + w);
    }

    /** Корабли: ядро на суше, поле строится через неё, но встать на сушу нельзя. */
    private static void naval(){
        int w = 10, h = 3;
        int[] base = new int[w * h];
        Arrays.fill(base, 1);
        for(int y = 0; y < h; y++){
            for(int x = 6; x < w; x++) base[x + y * w] = 7000;
        }
        RouteBuilder.Input in = input(w, h, base, new int[w * h], 9 + w, w);
        in.passLimit = 6000;
        RouteField field = new RouteBuilder().build(in, null);
        ok("из воды дорога к ядру на суше есть", field.dist[w] != FieldSolver.unreachable);
        int x = 0, y = 1, steps = 0;
        while(steps++ < 40){
            int next = field.next(x, y);
            if(next == x + y * w) break;
            x = next % w;
            y = next / w;
        }
        ok("корабль доплывает до берега и на сушу не лезет", x == 5);
    }

    private static void learning(){
        eq("кампания: казуальная", Learning.campaignDifficulty(0), 0.25f);
        eq("кампания: нормальная", Learning.campaignDifficulty(2), 1f);
        eq("кампания: истребляющая", Learning.campaignDifficulty(4), 2f);
        eq("кампания: номер за краем", Learning.campaignDifficulty(99), 2f);

        ok("сектор: низкая", Learning.sectorTier(0f) == 0 && Learning.sectorTier(0.24f) == 0);
        ok("сектор: средняя/высокая", Learning.sectorTier(0.25f) == 1 && Learning.sectorTier(0.5f) == 2);
        ok("сектор: угроза 1.0 и выше = истребляющая", Learning.sectorTier(1f) == 4 && Learning.sectorTier(3f) == 4);
        eq("множитель низкого сектора", Learning.sectorMultiplier(0), 0.8f);
        eq("множитель истребляющего сектора", Learning.sectorMultiplier(4), 1.3f);

        eq("0 игроков = 1 игрок", Learning.players(0), 1f);
        eq("3 игрока", Learning.players(3), 1.5f);
        eq("10 игроков - потолок", Learning.players(10), 2f);

        ok("авто на нормальной = поблажка", Learning.resolve(AttemptMode.auto, 2) == AttemptMode.mercy);
        ok("авто на тяжёлой = помнит", Learning.resolve(AttemptMode.auto, 3) == AttemptMode.remember);
        ok("явный режим не подменяется", Learning.resolve(AttemptMode.ignore, 4) == AttemptMode.ignore);
        ok("неверный номер режима = авто", AttemptMode.byIndex(-1) == AttemptMode.auto && AttemptMode.byIndex(9) == AttemptMode.auto);

        eq("помнит: 1-я попытка", Learning.attempts(AttemptMode.remember, 1), 1f);
        eq("помнит: 3-я попытка", Learning.attempts(AttemptMode.remember, 3), 1.2f);
        eq("помнит: потолок", Learning.attempts(AttemptMode.remember, 20), 1.5f);
        eq("поблажка: 2-я попытка ещё без неё", Learning.attempts(AttemptMode.mercy, 2), 1f);
        eq("поблажка: 3-я попытка", Learning.attempts(AttemptMode.mercy, 3), 0.9f);
        eq("поблажка: дно", Learning.attempts(AttemptMode.mercy, 20), 0.5f);
        eq("не влияет", Learning.attempts(AttemptMode.ignore, 7), 1f);

        eq("общий потолок", Learning.total(2f, 1.3f, 2f, 1.5f), 3f);
        eq("обычное произведение", Learning.total(1.5f, 1.2f, 1f, 1f), 1.8f);

        eq("память: 1-я попытка", Learning.carriedXp(AttemptMode.remember, 1, 800f), 0f);
        eq("память: 2-я попытка", Learning.carriedXp(AttemptMode.remember, 2, 800f), 200f);
        eq("память: при поблажке нет", Learning.carriedXp(AttemptMode.mercy, 5, 800f), 0f);
    }

    private static void grid(){
        IntelGrid g = new IntelGrid(200, 130);
        ok("размер сетки с округлением вверх", g.width == 50 && g.height == 33 && g.length == 50 * 33);
        ok("тайл (0,0) - клетка 0", g.cellX(0f) == 0 && g.cellY(0f) == 0);
        ok("тайл 3 - клетка 0, тайл 4 - клетка 1", g.cellX(3 * 8f) == 0 && g.cellX(4 * 8f) == 1);
        ok("за краями прижимается", g.cellX(-500f) == 0 && g.cellX(100000f) == 49);
        eq("центр клетки 0 - между тайлами 1 и 2", IntelGrid.center(0), 12f);

        //круг: все клетки с центром внутри получили значение, все снаружи - нет
        float x = 800f, y = 500f, radius = 170f;
        g.addDisc(g.ground, x, y, radius, 0f, 5f);
        boolean exact = true;
        for(int cy = 0; cy < g.height; cy++){
            for(int cx = 0; cx < g.width; cx++){
                float dx = IntelGrid.center(cx) - x, dy = IntelGrid.center(cy) - y;
                boolean own = cx == g.cellX(x) && cy == g.cellY(y);
                boolean inside = Math.sqrt(dx * dx + dy * dy) <= radius || own;
                float v = g.ground[cx + cy * g.width];
                if(inside ? v != 5f : v != 0f) exact = false;
            }
        }
        ok("круг закрашен ровно по радиусу", exact);

        IntelGrid.clear(g.ground);
        g.addDisc(g.ground, x, y, 290f, 100f, 1f);
        eq("кольцо: в мёртвой зоне пусто", g.sample(g.ground, x, y), 0f);
        eq("кольцо: в рабочей зоне есть", g.sample(g.ground, x + 200f, y), 1f);
        eq("кольцо: дальше дальности пусто", g.sample(g.ground, x + 340f, y), 0f);

        IntelGrid.clear(g.ground);
        g.addDisc(g.ground, x, y, 1f, 0f, 2f);
        g.addDisc(g.ground, x, y, 1f, 0f, 2f);
        eq("крошечный радиус красит свою клетку и складывается", g.sample(g.ground, x, y), 4f);

        IntelGrid.clear(g.ground);
        g.addDisc(g.ground, 0f, 0f, 500f, 0f, 1f);
        g.addDisc(g.ground, 199 * 8f, 129 * 8f, 500f, 0f, 1f);
        g.addDisc(g.ground, -4000f, -4000f, 100f, 0f, 1f);
        ok("круги у краёв и за картой не падают", IntelGrid.max(g.ground) >= 1f);

        IntelGrid.clear(g.deaths);
        g.deaths[0] = 10f;
        g.deaths[1] = 0.08f;
        IntelGrid.decay(g.deaths, 0.5f);
        eq("затухание", g.deaths[0], 5f);
        eq("мелкий хвост обнуляется", g.deaths[1], 0f);
    }

    private static void tactics(){
        float last = 0f;
        boolean ascending = true;
        for(Tactic t : Tactic.values()){
            if(t.threshold <= last) ascending = false;
            last = t.threshold;
        }
        ok("пороги тактик идут по возрастанию", ascending);

        boolean consistent = true;
        for(Tactic t : Tactic.values()){
            float at = t.threshold;
            if(t.unlockedAt(at - 1f)) consistent = false;
            if(t.unlockedAt(at) != t.ready) consistent = false;
            if(t.unlockedAt(at + 100f) != t.ready) consistent = false;
        }
        ok("тактика открывается ровно на пороге, и только готовая", consistent);

        boolean merciless = true;
        for(Tactic t : Tactic.values()){
            if(t.unlockedAt(0f, true) != t.ready || t.unlockedAt(0f, false)) merciless = false;
            if(t.unlockedAt(t.threshold, false) != t.unlockedAt(t.threshold)) merciless = false;
        }
        ok("беспощадный режим открывает все готовые тактики без опыта, неготовые - нет", merciless);
    }

    static void ok(String name, boolean value){
        if(value){
            passed++;
        }else{
            failed++;
            System.out.println("УПАЛО: " + name);
        }
    }

    private static void eq(String name, float actual, float expected){
        if(Math.abs(actual - expected) < 0.0001f){
            passed++;
        }else{
            failed++;
            System.out.println("УПАЛО: " + name + " - получено " + actual + ", ждали " + expected);
        }
    }
}
