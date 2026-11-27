import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;

/** Проверки правил воздушного транспорта. */
public class TransportUnitTests{
    static void run(){
        choice();
        health();
        forecast();
        roads();
    }

    private static void choice(){
        ok("мелкий паук важнее крупного пешего",
            TransportRules.score(true, 8f, 400f) > TransportRules.score(false, 30f, 0f));
        ok("из двух пеших берём крупного", TransportRules.score(false, 22f, 100f) > TransportRules.score(false, 8f, 100f));
        ok("из двух одинаковых - ближнего", TransportRules.score(false, 10f, 50f) > TransportRules.score(false, 10f, 200f));
        ok("высаживаем с дальности груза", Math.abs(TransportRules.dropDistance(240f) - 264f) < 0.01f);
        ok("кинжалу и меньше не ближе минимума",
            TransportRules.dropDistance(0f) == TransportRules.dropDistance(100f) && TransportRules.dropDistance(0f) >= 150f);
        ok("а дальнобойному не дальше максимума",
            TransportRules.dropDistance(500f) == TransportRules.dropDistance(2000f) && TransportRules.dropDistance(500f) <= 330f);
    }

    private static void health(){
        ok("треть здоровья - ранен", TransportRules.wounded(34f, 100f) && !TransportRules.wounded(36f, 100f));
        ok("за новый груз берётся только заметно более целый",
            !TransportRules.fitToStart(50f, 100f) && TransportRules.fitToStart(70f, 100f)
                && TransportRules.startShare > TransportRules.woundedShare);
    }

    /** Воздушное поле по крупным клеткам с одной целью. */
    private static RouteField air(int width, int height, int goal){
        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = width;
        in.height = height;
        in.penalty = new int[width * height];
        in.penaltyWidth = width;
        in.penaltyCell = 1;
        in.sources = new int[]{goal};
        in.sourceCount = 1;
        in.goals = new int[]{goal};
        in.diagonal = true;
        in.wantOwner = true;
        in.starts = new int[0];
        in.corridorRadius = 1;
        return new RouteBuilder().build(in, null);
    }

    private static void forecast(){
        //полоса 20x1 крупных клеток, цель в нулевой, летим из девятнадцатой
        RouteField field = air(20, 1, 0);
        float[] dps = new float[20];
        TransportRules.Forecast f = new TransportRules.Forecast();
        float goal = IntelGrid.center(0), cell = IntelGrid.cellSize;

        TransportRules.forecast(field, dps, 19, 2f, goal, goal, cell, f);
        ok("чистое небо - ни урона, ни огня впереди", f.damage == 0f && f.dangerIn < 0);
        ok("с чистой дорогой не высаживаемся", !TransportRules.doomed(f, 1f));

        //одна клетка огня на 60 урона в секунду; при 2 за тик клетка пролетается за 16 тиков
        dps[10] = 60f;
        TransportRules.forecast(field, dps, 19, 2f, goal, goal, cell, f);
        ok("урон - это урон в секунду на время пролёта клетки", Math.abs(f.damage - 60f * cell / 2f / 60f) < 0.01f);
        ok("и посчитано, через сколько клеток начинается огонь", f.dangerIn == 8);
        ok("пока огонь далеко, летим дальше, даже если он смертелен", !TransportRules.doomed(f, 1f));

        TransportRules.forecast(field, dps, 12, 2f, goal, goal, cell, f);
        ok("огонь рядом и смертелен - пора высаживать", f.dangerIn == 1 && TransportRules.doomed(f, f.damage));
        ok("а крепкий носитель такой огонь пролетает", !TransportRules.doomed(f, f.damage * 3f));

        float half = f.damage;
        TransportRules.forecast(field, dps, 12, 4f, goal, goal, cell, f);
        ok("вдвое быстрее - вдвое меньше урона", Math.abs(f.damage - half / 2f) < 0.01f);

        //круг высадки радиусом в двенадцать клеток кончается раньше огня
        TransportRules.forecast(field, dps, 19, 2f, goal, goal, cell * 12f, f);
        ok("огонь за местом высадки не считается", f.damage == 0f && f.dangerIn < 0);

        TransportRules.forecast(field, dps, 19, 0f, goal, goal, cell, f);
        ok("у неподвижного прогноза нет", f.damage == 0f && f.dangerIn < 0);
    }

    /** Наземное поле 30x6 тайлов с целью слева; base - игровая стоимость клеток. */
    private static RouteField land(int[] base){
        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = 30;
        in.height = 6;
        in.base = base;
        in.penaltyWidth = 8;
        in.penalty = new int[8 * 2];
        in.penaltyCell = 4;
        in.sources = new int[]{3 * 30};
        in.sourceCount = 1;
        in.starts = new int[0];
        in.corridorRadius = 1;
        return new RouteBuilder().build(in, null);
    }

    private static int[] ground(){
        int[] base = new int[30 * 6];
        for(int i = 0; i < base.length; i++) base[i] = 1;
        return base;
    }

    private static void roads(){
        ok("по сухой земле дорога есть", TransportRules.roadFrom(land(ground()), 20, 3));

        int[] wall = ground();
        for(int y = 0; y < 6; y++) wall[10 + y * 30] = -1;
        RouteField walled = land(wall);
        ok("за глухой стеной высаживать незачем", !TransportRules.roadFrom(walled, 20, 3));
        ok("а по ту её сторону - можно", TransportRules.roadFrom(walled, 5, 3));

        int[] river = ground();
        for(int y = 0; y < 6; y++) river[10 + y * 30] = 6001;
        RouteField wet = land(river);
        ok("перед глубокой водой пассажир встал бы - не высаживаем", !TransportRules.roadFrom(wet, 20, 3));
        ok("за водой - можно", TransportRules.roadFrom(wet, 5, 3));

        int[] shallow = ground();
        for(int y = 0; y < 6; y++) shallow[10 + y * 30] = 80;
        ok("мелкая вода дороге не помеха", TransportRules.roadFrom(land(shallow), 20, 3));
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
