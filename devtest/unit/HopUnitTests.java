import rampant.logic.*;

/** Проверки правил подскока от огня, не достающего летящих. */
public class HopUnitTests{
    static void run(){
        ok("слишком рано не взлетают", !HopRules.due(HopRules.lead + 1f));
        ok("перед самым ударом - пора", HopRules.due(HopRules.lead) && HopRules.due(1f));
        ok("после удара взлетать поздно", !HopRules.due(0f) && !HopRules.due(-5f));
        //самый медленный на подъём (скорость 0.02) должен успеть оторваться: «летит» - это высота от 0.09
        ok("запаса хватает самому тяжёлому", HopRules.lead * 0.02f >= 0.09f * 2f);

        near("заряд только начат - ждать весь", HopRules.chargeLeft(0f, 40f), 40f);
        near("наполовину - половину", HopRules.chargeLeft(0.5f, 40f), 20f);
        near("полный заряд - выстрел вот-вот", HopRules.chargeLeft(1f, 40f), 1f);
        near("снаряд летит расстояние, делённое на скорость", HopRules.flight(60f, 3f), 20f);
        near("луч достаёт сразу", HopRules.flight(60f, 0f), 0f);

        ok("стоящий прямо на линии - под лучом", HopRules.onBeam(100f, 0f, 0f, 170f, 8f));
        ok("и под повёрнутым", HopRules.onBeam(0f, 100f, 90f, 170f, 8f)
            && HopRules.onBeam(-70f, -70f, 225f, 170f, 8f));
        ok("стоящий сбоку - нет", !HopRules.onBeam(100f, 30f, 0f, 170f, 8f));
        ok("за спиной у турели - нет", !HopRules.onBeam(-40f, 0f, 0f, 170f, 8f));
        ok("дальше длины луча - нет", !HopRules.onBeam(200f, 0f, 0f, 170f, 8f));
        ok("толстого луч задевает с большего отступа", !HopRules.onBeam(100f, 15f, 0f, 170f, 8f)
            && HopRules.onBeam(100f, 15f, 0f, 170f, 30f));

        float spent = 0f;
        for(int i = 0; i < 1000; i++) spent = HopRules.spend(spent, 1f, true);
        near("накопленное в воздухе ограничено терпением", spent, HopRules.patience);
        for(int i = 0; i < 1000; i++) spent = HopRules.spend(spent, 1f, false);
        near("земля возвращает всё", spent, 0f);
    }

    private static void near(String name, float actual, float expected){
        ok(name + " (получено " + actual + ", ждали " + expected + ")", Math.abs(actual - expected) < 0.01f);
    }

    private static void ok(String name, boolean value){
        UnitTests.ok("подскок: " + name, value);
    }
}
