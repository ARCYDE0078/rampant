import rampant.logic.*;
import rampant.path.*;

/** Проверки правил клещей: размер приманки, полоса вдоль главной дороги и то, годится ли обход. */
public class PincerUnitTests{
    static void run(){
        sizes();
        bandShape();
        verdicts();
        detour();
    }

    private static void sizes(){
        ok("приманка - четверть отряда", PincerRules.decoySize(8) == 2 && PincerRules.decoySize(12) == 3
            && PincerRules.decoySize(20) == 5);
        ok("но не меньше двух и не больше шести",
            PincerRules.decoySize(4) == PincerRules.decoyMin && PincerRules.decoySize(32) == PincerRules.decoyMax);
        ok("у основных сил всегда больше половины",
            PincerRules.minSize - PincerRules.decoySize(PincerRules.minSize) > PincerRules.minSize / 2);
        ok("приманка в бою и половина на месте - бьём", PincerRules.strikeNow(true, 10, 5));
        ok("без шума ждём как обычно", !PincerRules.strikeNow(false, 10, 10));
        ok("и малой горсткой не бьём", !PincerRules.strikeNow(true, 10, 4));
        ok("а на пустом месте бить некому", !PincerRules.strikeNow(true, 0, 0));
    }

    private static void bandShape(){
        //дорога по строке 20 поля 80x40, крупная клетка - 4x4
        int width = 80, cell = 4, coarseW = 20, coarseH = 10, row = 20;
        int[] path = new int[width];
        for(int i = 0; i < width; i++) path[i] = i + row * width;
        int[] band = PincerRules.band(path, width, width, coarseW, coarseH, cell);

        int line = row / cell, first = PincerRules.startSkip / cell, r = PincerRules.bandRadius;
        ok("полоса идёт вдоль дороги до самого конца",
            band[10 + line * coarseW] == PincerRules.bandPenalty && band[coarseW - 1 + line * coarseW] == PincerRules.bandPenalty);
        ok("начало дороги полосой не накрыто", band[0 + line * coarseW] == 0);
        ok("начало полосы отстоит от старта на запас и радиус",
            band[first - r + line * coarseW] > 0 && band[first - r - 1 + line * coarseW] == 0);
        ok("в стороны - ровно на радиус", band[10 + (line - r) * coarseW] > 0 && band[10 + (line + r) * coarseW] > 0
            && band[10 + (line - r - 1) * coarseW] == 0 && band[10 + (line + r + 1) * coarseW] == 0);

        //дорога по самому краю карты не выходит за массив
        for(int i = 0; i < width; i++) path[i] = i;
        boolean fine = true;
        try{
            PincerRules.band(path, width, width, coarseW, coarseH, cell);
        }catch(ArrayIndexOutOfBoundsException e){
            fine = false;
        }
        ok("у края карты полоса обрезается", fine);

        for(int i = 0; i < width; i++) path[i] = i + row * width;
        ok("та же дорога целиком идёт по своей полосе", PincerRules.shared(path, width, width, band, coarseW, cell) == 1f);
        int[] far = new int[width];
        for(int i = 0; i < width; i++) far[i] = i + 38 * width;
        ok("дорога в стороне с полосой не пересекается", PincerRules.shared(far, width, width, band, coarseW, cell) == 0f);
        ok("слишком короткая дорога обходом не считается",
            PincerRules.shared(far, PincerRules.startSkip + PincerRules.goalSkip, width, band, coarseW, cell) == 1f);
    }

    private static void verdicts(){
        ok("своя сторона и не намного дороже - годится", PincerRules.viable(1000, 1500, 0.1f));
        ok("жмётся к главной - не годится", !PincerRules.viable(1000, 1000, PincerRules.maxShared + 0.05f));
        ok("вдвое с лишним дороже - не годится", !PincerRules.viable(10000, 21000, 0f));
        ok("на короткой дороге небольшая разница не мешает", PincerRules.viable(200, 600, 0f));
    }

    /** Поле с двумя проходами вокруг глухого блока: обход обязан уйти в другой проход. */
    private static void detour(){
        int width = 100, height = 60, cell = 4, coarseW = 25, coarseH = 15;
        int[] base = new int[width * height];
        for(int y = 0; y < height; y++){
            for(int x = 0; x < width; x++){
                base[x + y * width] = x >= 20 && x < 70 && y >= 16 && y < 44 ? -1 : 1;
            }
        }
        int goal = 5 + 10 * width, start = 95 + 12 * width;
        int[] main = new int[width * height], flank = new int[width * height];

        RouteField straight = field(width, height, base, coarseW, coarseH, cell, null, goal);
        int mainCount = straight.trace(start, main);
        ok("главная дорога доходит до цели", straight.dist[main[mainCount - 1]] == 0);
        ok("и идёт ближним, нижним проходом", reaches(main, mainCount, width, 20, 70, 0, 16)
            && !reaches(main, mainCount, width, 20, 70, 44, 60));

        int[] band = PincerRules.band(main, mainCount, width, coarseW, coarseH, cell);
        RouteField around = field(width, height, base, coarseW, coarseH, cell, band, goal);
        int flankCount = around.trace(start, flank);
        ok("обход тоже доходит до цели", around.dist[flank[flankCount - 1]] == 0);
        ok("и идёт дальним, верхним проходом", reaches(flank, flankCount, width, 20, 70, 44, 60)
            && !reaches(flank, flankCount, width, 20, 70, 0, 16));
        float shared = PincerRules.shared(flank, flankCount, width, band, coarseW, cell);
        ok("середина обхода с главной дорогой почти не пересекается", shared <= PincerRules.maxShared);

        //верхний проход закрыт - обходить негде, и это должно быть видно по доле общей дороги
        for(int y = 44; y < 60; y++){
            for(int x = 40; x < 45; x++) base[x + y * width] = -1;
        }
        RouteField only = field(width, height, base, coarseW, coarseH, cell, band, goal);
        flankCount = only.trace(start, flank);
        ok("с одним проходом обход жмётся к главной дороге",
            PincerRules.shared(flank, flankCount, width, band, coarseW, cell) > PincerRules.maxShared);

        int[] tiny = new int[5];
        ok("протяжка дороги не вылезает из буфера", only.trace(start, tiny) == 5 && tiny[0] == start);
    }

    private static RouteField field(int width, int height, int[] base, int coarseW, int coarseH, int cell,
                                    int[] band, int goal){
        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = width;
        in.height = height;
        in.base = base;
        in.penalty = new int[coarseW * coarseH];
        if(band != null){
            for(int i = 0; i < band.length; i++) in.penalty[i] += band[i];
        }
        in.penaltyWidth = coarseW;
        in.penaltyCell = cell;
        in.sources = new int[]{goal};
        in.sourceCount = 1;
        in.goals = new int[]{goal};
        in.diagonal = true;
        in.starts = new int[0];
        in.corridorRadius = RouteBuilder.groundCorridor;
        return new RouteBuilder().build(in, null);
    }

    /** Заходит ли дорога в прямоугольник [x0, x1) x [y0, y1). */
    private static boolean reaches(int[] path, int count, int width, int x0, int x1, int y0, int y1){
        for(int i = 0; i < count; i++){
            int x = path[i] % width, y = path[i] / width;
            if(x >= x0 && x < x1 && y >= y0 && y < y1) return true;
        }
        return false;
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
