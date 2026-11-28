import rampant.logic.*;

/** Упреждение в погоне за юнитом игрока. */
public class HuntUnitTests{
    static void run(){
        near("стоящую добычу догоняют за расстояние, делённое на скорость",
            HuntRules.leadTime(100f, 0f, 0f, 0f, 2f), 50f);
        near("убегающую - по разнице скоростей", HuntRules.leadTime(60f, 0f, 1f, 0f, 3f), 30f);
        near("идущую навстречу - по сумме", HuntRules.leadTime(60f, 0f, -1f, 0f, 2f), 20f);
        near("убегающую быстрее нас дальше потолка не угадываем",
            HuntRules.leadTime(100f, 0f, 4f, 0f, 2f), HuntRules.maxLead);
        near("равную по скорости, убегающую прямо, не догнать - тоже потолок",
            HuntRules.leadTime(100f, 0f, 2f, 0f, 2f), HuntRules.maxLead);
        near("равную по скорости, идущую навстречу, встречаем посередине",
            HuntRules.leadTime(100f, 0f, -2f, 0f, 2f), 25f);
        near("далёкую - не дальше потолка", HuntRules.leadTime(1000f, 0f, 0f, 0f, 2f), HuntRules.maxLead);
        near("уже на месте", HuntRules.leadTime(0f, 0f, 3f, 0f, 2f), 0f);

        //уходит поперёк: в точке упреждения мы с ней должны оказаться одновременно
        float time = HuntRules.leadTime(80f, 0f, 0f, 1.5f, 2.5f);
        near("уходящую вбок встречаем там, куда успеваем оба",
            (float)Math.hypot(80f, 1.5f * time), 2.5f * time);

        near("обычного игрока ждут без прикрытия весь срок", HuntRules.exposure(false), HuntRules.exposure);
        near("строящего - почти не ждут", HuntRules.exposure(true), HuntRules.builderExposure);
        UnitTests.ok("строящего ждут меньше, а помнят о стройке дольше пауз между блоками",
            HuntRules.builderExposure < HuntRules.exposure && HuntRules.buildMemory > HuntRules.exposure);

        UnitTests.ok("охота короче передышки после неё", HuntRules.duration < HuntRules.cooldown);
        UnitTests.ok("охотников не меньше двух и не больше потолка",
            HuntRules.minHunters >= 2 && HuntRules.maxHunters >= HuntRules.minHunters);
    }

    private static void near(String name, float actual, float expected){
        UnitTests.ok(name + " (получено " + actual + ", ждали " + expected + ")", Math.abs(actual - expected) < 0.01f);
    }
}
