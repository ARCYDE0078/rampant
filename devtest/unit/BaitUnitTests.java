import rampant.logic.*;

import java.util.*;

/** Проверки правил приманок: какие турели тяжёлые, кто годится в приманки, где и сколько ждать. */
public class BaitUnitTests{
    static void run(){
        turrets();
        who();
        smallest();
        where();
        patience();
        tactic();
    }

    private static void turrets(){
        ok("приманки: Предвестник тяжёлый", BaitRules.heavy(1350f, 200f, 500f));
        ok("приманки: на самих порогах ещё тяжёлый",
            BaitRules.heavy(BaitRules.minVolley, BaitRules.minReload, BaitRules.maxRange));
        ok("приманки: слабый залп не в счёт", !BaitRules.heavy(BaitRules.minVolley - 1f, 200f, 500f));
        ok("приманки: скорострельная не в счёт", !BaitRules.heavy(1350f, BaitRules.minReload - 1f, 500f));
        ok("приманки: слишком дальняя не в счёт", !BaitRules.heavy(1350f, 600f, 1350f));
    }

    private static void who(){
        ok("приманки: кинжал дешевле крепости", BaitRules.cheap(150f, 900f));
        ok("приманки: ровно втрое дешевле - годится", BaitRules.cheap(300f, 900f));
        ok("приманки: почти равный не приманка", !BaitRules.cheap(550f, 900f));
        ok("приманки: пустая ячейка не приманка", !BaitRules.cheap(Float.MAX_VALUE, 900f));
        ok("приманки: ради большого залпа стоит ждать", BaitRules.worth(1350f, 9000f));
        ok("приманки: царапину гигант не пережидает", !BaitRules.worth(1350f, 24000f));
    }

    private static void smallest(){
        float[] smallest = new float[3];
        Arrays.fill(smallest, Float.MAX_VALUE);
        BaitRules.keepSmallest(smallest, 900f);
        BaitRules.keepSmallest(smallest, 150f);
        ok("приманки: двоих мало", smallest[0] == 150f && smallest[1] == 900f && smallest[2] == Float.MAX_VALUE);
        BaitRules.keepSmallest(smallest, 500f);
        BaitRules.keepSmallest(smallest, 120f);
        BaitRules.keepSmallest(smallest, 9000f);
        ok("приманки: остаются три самых маленьких по порядку",
            smallest[0] == 120f && smallest[1] == 150f && smallest[2] == 500f);
        BaitRules.keepSmallest(smallest, 150f);
        ok("приманки: одинаковые считаются каждый", smallest[1] == 150f && smallest[2] == 150f);
    }

    private static void where(){
        ok("приманки: ждут у самого края", BaitRules.waitingSpot(500f + BaitRules.edgeGap + 1f, 500f));
        ok("приманки: на дальнем краю полосы ещё ждут", BaitRules.waitingSpot(500f + BaitRules.holdZone, 500f));
        ok("приманки: далеко от края идут дальше", !BaitRules.waitingSpot(500f + BaitRules.holdZone + 1f, 500f));
        ok("приманки: уже зашедший не останавливается", !BaitRules.waitingSpot(499f, 500f));
        ok("приманки: вплотную к краю тоже не стоят", !BaitRules.waitingSpot(500f + BaitRules.edgeGap, 500f));
        ok("приманки: полоса шире шага самого быстрого за тик", BaitRules.holdZone - BaitRules.edgeGap > 8f);
        ok("приманки: готовая турель держит", BaitRules.loaded(200f, 200f));
        ok("приманки: перезаряженная наполовину ещё держит", BaitRules.loaded(100f, 200f));
        ok("приманки: только что стрелявшая открыта", !BaitRules.loaded(0f, 200f));
    }

    private static void patience(){
        ok("приманки: терпение копится", BaitRules.spent(300f, 100f) == 300f);
        ok("приманки: после долгого перерыва восстанавливается", BaitRules.spent(300f, BaitRules.restTicks) == 0f);
        ok("приманки: перерыв длиннее всего ожидания", BaitRules.restTicks > BaitRules.maxWait);
    }

    private static void tactic(){
        ok("приманки: тактика открывается после диверсий",
            Tactic.bait.ready && Tactic.bait.threshold > Tactic.sabotage.threshold);
        ok("приманки: до порога закрыта, на пороге открыта",
            !Tactic.bait.unlockedAt(Tactic.bait.threshold - 1f) && Tactic.bait.unlockedAt(Tactic.bait.threshold));
        ok("приманки: беспощадному режиму порог не нужен", Tactic.bait.unlockedAt(0f, true));
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
