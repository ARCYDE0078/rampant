import rampant.intel.IntelGrid;
import rampant.logic.*;
import rampant.squad.*;

/** Проверки правил налётов: веса целей, выбор скопления, состав и срок. */
public class RaidUnitTests{
    static void run(){
        generators();
        noise();
        scores();
        party();
        walking();
        timing();
        layers();
        supportNodes();
    }

    private static void supportNodes(){
        ok("узел без связей с обороной и поддержкой - не цель", RaidRules.powerNode(false, 0) == 0f);
        ok("узел сети обороны весит как раньше", near(RaidRules.powerNode(true, 0), RaidRules.node));
        ok("узел с одним блоком поддержки - уже самостоятельная цель",
            RaidRules.powerNode(false, 1) >= RaidRules.minValue);
        ok("он весомее простого узла и батареи", RaidRules.powerNode(false, 1) > RaidRules.node
            && RaidRules.powerNode(false, 1) > RaidRules.battery);
        ok("чем больше блоков поддержки, тем ценнее", RaidRules.powerNode(false, 2) > RaidRules.powerNode(false, 1)
            && RaidRules.powerNode(true, 1) > RaidRules.powerNode(false, 1));
        ok("но не без конца", near(RaidRules.powerNode(false, 100), RaidRules.supportMax)
            && near(RaidRules.powerNode(true, 100), RaidRules.node + RaidRules.supportMax));
    }

    private static void layers(){
        IntelGrid grid = new IntelGrid(32, 24);
        float[] layer = new float[grid.length];
        layer[2 + 2 * grid.width] = 5f;
        layer[3 + 1 * grid.width] = 3f;
        layer[4 + 2 * grid.width] = 100f;
        ok("сумма берёт клетку с соседями и не дальше", near(grid.around(layer, 2, 2), 8f));
        ok("наибольшее - тоже", near(grid.maxAround(layer, 2, 2), 5f) && near(grid.maxAround(layer, 3, 2), 100f));
        layer[0] = 7f;
        layer[grid.length - 1] = 9f;
        ok("у края карты соседей просто меньше",
            near(grid.around(layer, 0, 0), 7f) && near(grid.around(layer, grid.width - 1, grid.height - 1), 9f));
        ok("через край сумма не заворачивает на соседнюю строку", near(grid.around(layer, grid.width - 1, 1), 0f));

        float[] smooth = {9f, 9f, 9f}, raw = {0f, 2f, 0f}, mask = {1f, 3f, 0f};
        IntelGrid.settle(smooth, raw, mask);
        ok("под маской память брошена, вне неё цела", smooth[0] == 0f && smooth[1] == 2f && smooth[2] == 9f);
    }

    private static void generators(){
        float solar = RaidRules.generator(7f, true, true), combustion = RaidRules.generator(60f, true, true),
            steam = RaidRules.generator(330f, true, true), thorium = RaidRules.generator(900f, true, true),
            impact = RaidRules.generator(7800f, true, true);
        ok("чем больше даёт генератор, тем он ценнее", solar < combustion && combustion < steam && steam < thorium);
        ok("вес зажат между краями", solar == RaidRules.generatorMin && impact == RaidRules.generatorMax);
        ok("реактор, питающий оборону, сам по себе стоит налёта", thorium >= RaidRules.minValue);
        ok("а панелей на налёт нужен целый десяток", solar * 9 < RaidRules.minValue);
        ok("в посторонней сети - куда дешевле",
            near(RaidRules.generator(900f, false, true), thorium * RaidRules.otherGrid));
        ok("стоящий без топлива - тоже",
            near(RaidRules.generator(900f, true, false), thorium * RaidRules.idleGenerator));
        ok("без выработки вес не уходит в минус", RaidRules.generator(-5f, true, true) == RaidRules.generatorMin);
    }

    private static void noise(){
        ok("за полупериод тишины шум стихает вдвое",
            near(RaidRules.activity(1f, false, RaidRules.noiseHalfLife), 0.5f));
        ok("и за столько же работы набирает половину",
            near(RaidRules.activity(0f, true, RaidRules.noiseHalfLife), 0.5f));
        float value = 0f;
        for(int i = 0; i < 10; i++) value = RaidRules.activity(value, true, RaidRules.noiseHalfLife / 10f);
        ok("мелкими шагами выходит то же самое", near(value, 0.5f));
        ok("за один обход одна вспышка работы почти не слышна", RaidRules.activity(0f, true, 180f) < 0.1f);
        ok("постоянная работа держит полный шум", near(RaidRules.activity(1f, true, 180f), 1f));
    }

    private static void scores(){
        ok("одна опустевшая турель уже стоит налёта", RaidRules.score(RaidRules.emptyTurret, 0f, 0f, 0f) > 0f);
        ok("а один работающий бур патронов - нет",
            RaidRules.score(RaidRules.ammoDrill + RaidRules.drillNoise, 0f, 0f, 0f) == 0f);
        ok("работающий завод патронов - да",
            RaidRules.score(RaidRules.ammoFactory + RaidRules.factoryNoise, 0f, 0f, 0f) >= RaidRules.minScore);
        ok("вес растёт, но упирается в потолок", RaidRules.soft(20f) > RaidRules.soft(10f)
            && RaidRules.soft(1000f) <= RaidRules.valueCap && RaidRules.soft(1000f) > RaidRules.valueCap - 0.01f);
        ok("малые суммы насыщение почти не режет", RaidRules.soft(4f) > 3.7f);
        ok("ферма из 40 буров не вдесятеро важнее четырёх", RaidRules.soft(240f) < RaidRules.soft(24f) * 2.5f);
        ok("пустой вес равен нулю", RaidRules.soft(0f) == 0f && RaidRules.soft(-3f) == 0f);

        float quiet = RaidRules.score(30f, 0f, 0f, 400f);
        ok("под огнём цель менее заманчива", RaidRules.score(30f, 0.5f, 0f, 400f) < quiet);
        ok("под самым плотным остаётся четверть",
            near(RaidRules.score(30f, 1f, 0f, 400f), quiet * (1f - RaidRules.threatWeight)));
        ok("доля огня зажата", RaidRules.score(30f, 7f, 0f, 400f) == RaidRules.score(30f, 1f, 0f, 400f)
            && RaidRules.score(30f, -1f, 0f, 400f) == quiet);
        ok("где недавно гибли - тоже", RaidRules.score(30f, 0f, RaidRules.deathsRef, 400f) < quiet * 0.51f);
        ok("и дальняя хуже ближней", RaidRules.score(30f, 0f, 0f, 2000f) < quiet);
        ok("под плотным огнём мелкая цель не окупается",
            RaidRules.score(RaidRules.minValue, 1f, 0f, 0f) < RaidRules.minScore);
    }

    private static void party(){
        ok("двоим в налёт идти не с чем", RaidRules.raiders(2, 2) == 0 && RaidRules.raiders(6, 2) == 0);
        ok("маленький отряд уходит целиком", RaidRules.raiders(3, 3) == 3
            && RaidRules.raiders(RaidRules.maxWhole, 6) == 6);
        ok("от среднего отделяется треть", RaidRules.raiders(12, 12) == 4 && RaidRules.raiders(18, 18) == 6);
        ok("но не меньше трёх", RaidRules.raiders(9, 7) == RaidRules.minRaiders);
        ok("и не больше восьми", RaidRules.raiders(32, 32) == RaidRules.maxRaiders);
        ok("если оставшимся не хватит на отряд, идут все", RaidRules.raiders(12, 4) == 4);
        for(int size = RaidRules.maxWhole + 1; size <= SquadRules.maxSize; size++){
            for(int eligible = RaidRules.minRaiders; eligible <= size; eligible++){
                int n = RaidRules.raiders(size, eligible);
                if(n != eligible && (n < RaidRules.minRaiders || eligible - n < SquadRules.minToRally)){
                    ok("раздел всегда оставляет две полноценные части: " + size + "/" + eligible + " -> " + n, false);
                    return;
                }
            }
        }
        ok("раздел всегда оставляет две полноценные части", true);
    }

    private static void walking(){
        ok("недалёкий крюк - можно", RaidRules.worthWalking(4000, 8000));
        ok("в несколько раз дороже дороги к ядру - нет", !RaidRules.worthWalking(4000, 12000));
        ok("рядом с ядром небольшой запас не мешает", RaidRules.worthWalking(100, 800));
        ok("по воздуху то же по прямой", RaidRules.worthFlying(1000f, 3000f) && !RaidRules.worthFlying(1000f, 3600f));
    }

    private static void timing(){
        ok("близкая цель - срок всё равно не меньше минуты",
            RaidRules.activeTicks(80f, 0.5f) == RaidRules.minActiveTicks);
        float middle = RaidRules.activeTicks(1600f, 0.5f);
        ok("дальняя - дольше", middle > RaidRules.minActiveTicks && middle < RaidRules.maxActiveTicks);
        ok("времени заметно больше, чем на одну только дорогу", middle > 1600f / 0.5f * 1.5f);
        ok("но не бесконечно", RaidRules.activeTicks(100000f, 0.5f) == RaidRules.maxActiveTicks);
        ok("стоячие юниты не дают деления на ноль",
            RaidRules.activeTicks(800f, 0f) == RaidRules.maxActiveTicks);
    }

    private static boolean near(float a, float b){
        return Math.abs(a - b) < 0.001f;
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
