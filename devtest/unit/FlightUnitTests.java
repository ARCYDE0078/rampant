import rampant.intel.*;
import rampant.logic.*;
import rampant.path.*;

/** Проверки прогноза двух дорог и решения о взлёте. */
public class FlightUnitTests{
    static void run(){
        rules();
        traces();
    }

    private static FlightRules.Outlook outlook(float groundDanger, float airDanger, float groundLength,
                                               float airLength, int dangerIn){
        FlightRules.Outlook o = new FlightRules.Outlook();
        o.groundDanger = groundDanger;
        o.airDanger = airDanger;
        o.groundLength = groundLength;
        o.airLength = airLength;
        o.dangerIn = dangerIn;
        return o;
    }

    private static void rules(){
        ok("спокойная прямая дорога - идём пешком", !FlightRules.takeOff(outlook(0f, 0f, 100f, 100f, -1), 1.5f));
        ok("впереди огонь, а по воздуху чисто - взлетаем", FlightRules.takeOff(outlook(12f, 0f, 100f, 100f, 10), 1.5f));
        ok("огонь ещё далеко - пока идём и стреляем",
            !FlightRules.takeOff(outlook(12f, 0f, 100f, 100f, 40), 1.5f));
        ok("по воздуху так же опасно - не взлетаем",
            !FlightRules.takeOff(outlook(12f, 14f, 100f, 100f, 10), 1.5f));
        ok("скорость в полёте сокращает время под огнём",
            FlightRules.takeOff(outlook(20f, 16f, 100f, 100f, 10), 2f)
                && !FlightRules.takeOff(outlook(20f, 16f, 100f, 100f, 10), 1f));
        ok("длинный крюк по земле при чистом небе - срезаем",
            FlightRules.takeOff(outlook(0f, 0f, 200f, 90f, -1), 1.5f));
        ok("небольшой крюк того не стоит", !FlightRules.takeOff(outlook(0f, 0f, 130f, 90f, -1), 1.5f));
        ok("дороги по земле нет вовсе - летим",
            FlightRules.takeOff(outlook(0f, 0f, FlightRules.noRoad, 90f, -1), 1.5f));
        ok("дороги по земле нет, а небо под огнём - остаёмся",
            !FlightRules.takeOff(outlook(0f, 9f, FlightRules.noRoad, 90f, -1), 1.5f));
        FlightRules.Outlook water = outlook(0f, 0f, 100f, 100f, -1);
        water.waterIn = 10;
        ok("впереди вода по пояс - перелетаем", FlightRules.takeOff(water, 1.5f));
        water.waterIn = 60;
        ok("до воды ещё далеко - пока идём", !FlightRules.takeOff(water, 1.5f));
        ok("уже летя, держимся и при меньшей выгоде",
            !FlightRules.takeOff(outlook(4f, 0f, 100f, 100f, 25), 1.5f)
                && FlightRules.stayUp(outlook(4f, 0f, 100f, 100f, 25), 1.5f));
        ok("огонь позади - садимся", !FlightRules.stayUp(outlook(0f, 0f, 60f, 58f, -1), 1.5f));
    }

    /** Наземное поле с заданной игровой стоимостью клеток. */
    private static RouteField field(int width, int height, int goal, int[] base){
        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = width;
        in.height = height;
        in.base = base;
        in.penaltyWidth = (width + 3) / 4;
        in.penalty = new int[in.penaltyWidth * ((height + 3) / 4)];
        in.penaltyCell = 4;
        in.sources = new int[]{goal};
        in.sourceCount = 1;
        in.starts = new int[0];
        in.corridorRadius = 1;
        return new RouteBuilder().build(in, null);
    }

    /** Поле по тайлам с одной целью; blocked - непроходимые клетки (null - всё проходимо). */
    private static RouteField field(int width, int height, int goal, boolean air, boolean[] blocked){
        RouteBuilder.Input in = new RouteBuilder.Input();
        in.width = width;
        in.height = height;
        if(!air){
            int[] base = new int[width * height];
            for(int i = 0; i < base.length; i++) base[i] = blocked != null && blocked[i] ? -1 : 1;
            in.base = base;
        }
        in.penalty = new int[((width + 3) / 4) * ((height + 3) / 4)];
        in.penaltyWidth = (width + 3) / 4;
        in.penaltyCell = air ? 1 : 4;
        if(air){
            in.penalty = new int[width * height];
            in.penaltyWidth = width;
        }
        in.sources = new int[]{goal};
        in.sourceCount = 1;
        in.goals = new int[]{goal};
        in.diagonal = air;
        in.wantOwner = air;
        in.starts = new int[0];
        in.corridorRadius = 1;
        return new RouteBuilder().build(in, null);
    }

    private static void traces(){
        //полоса 40x8 тайлов, цель слева
        IntelGrid grid = new IntelGrid(40, 8);
        RouteField land = field(40, 8, 4 * 40, false, null);
        FlightRules.Outlook o = new FlightRules.Outlook();

        FlightRules.traceGround(land, grid, ThreatCost.light, 30, 4, o);
        ok("по спокойной прямой длина равна расстоянию, опасности нет",
            Math.abs(o.groundLength - 30f) < 0.5f && o.groundDanger == 0f && o.dangerIn < 0);

        //плотный огонь в крупных клетках на тайлах 12..19
        for(int cx = 3; cx <= 4; cx++){
            for(int cy = 0; cy < 2; cy++) grid.routeGround[cx + cy * grid.width] = 1e6f;
        }
        FlightRules.traceGround(land, grid, ThreatCost.light, 30, 4, o);
        ok("опасность - по числу тайлов под плотным огнём", Math.abs(o.groundDanger - 8f) < 0.01f);
        ok("и посчитано, через сколько тайлов он начинается", o.dangerIn == 11);

        ok("глубины на сухой дороге нет", o.waterIn < 0);
        int[] base = new int[40 * 8];
        for(int i = 0; i < base.length; i++) base[i] = i % 40 == 20 ? 6001 : 1;
        FlightRules.traceGround(field(40, 8, 4 * 40, base), grid, ThreatCost.light, 30, 4, o);
        ok("ручей на дороге замечен вместе с расстоянием до него", o.waterIn >= 8 && o.waterIn <= 11
            && o.groundLength < FlightRules.noRoad);

        boolean[] wall = new boolean[40 * 8];
        for(int y = 0; y < 8; y++) wall[20 + y * 40] = true;
        FlightRules.traceGround(field(40, 8, 4 * 40, false, wall), grid, ThreatCost.light, 30, 4, o);
        ok("за глухой стеной дороги по земле нет", o.groundLength == FlightRules.noRoad && o.groundDanger == 0f);

        RouteField air = field(grid.width, grid.height, 0, true, null);
        grid.routeAir[5] = 1e6f;
        boolean found = FlightRules.traceAir(air, grid, ThreatCost.light, 7, o);
        ok("воздушная дорога переведена из крупных клеток в тайлы",
            found && Math.abs(o.airLength - 7f * IntelGrid.cellTiles) < 0.5f);
        ok("и опасность в ней тоже в тайлах", Math.abs(o.airDanger - IntelGrid.cellTiles) < 0.01f);

        RouteField nowhere = field(grid.width, grid.height, -1, true, null);
        ok("лететь некуда - так и говорим", !FlightRules.traceAir(nowhere, grid, ThreatCost.light, 7, o));
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
