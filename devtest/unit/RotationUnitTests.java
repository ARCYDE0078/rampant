import rampant.logic.*;

/** Смена передовой: кому пора назад, какой лекарь годится и когда возвращаться. */
public class RotationUnitTests{
    static void run(){
        near("щит считается вместе со здоровьем", RotationRules.share(30f, 20f, 100f), 0.5f);
        near("сбитое силовое поле - не раны", RotationRules.share(60f, -500f, 100f), 0.6f);
        UnitTests.ok("раненый - только ниже порога", RotationRules.wounded(0.39f) && !RotationRules.wounded(0.4f));

        //нова: 10 здоровья раз в 4 секунды
        UnitTests.ok("нова годится кинжалу", RotationRules.useful(2.5f, 0f, 150f));
        UnitTests.ok("а крепости - нет: ждать пришлось бы две минуты", !RotationRules.useful(2.5f, 0f, 900f));
        UnitTests.ok("щит пульсара кинжалу годится", RotationRules.useful(0f, 40f, 150f));
        UnitTests.ok("а крепости он на один зуб", !RotationRules.useful(0f, 40f, 900f));
        UnitTests.ok("щит скипетра годится и крепости", RotationRules.useful(0f, 250f, 900f));
        UnitTests.ok("без лечения и щита - не лекарь", !RotationRules.useful(0f, 0f, 150f));

        UnitTests.ok("вылечился - пора в бой", RotationRules.recovered(0.75f, false));
        UnitTests.ok("а на полпути ещё рано", !RotationRules.recovered(0.7f, false));
        UnitTests.ok("под полным щитом хватает меньшего", RotationRules.recovered(0.55f, true));
        UnitTests.ok("но полный щит сам по себе не выздоровление", !RotationRules.recovered(0.45f, true));

        UnitTests.ok("нова дожидается кинжала", RotationRules.waits(120f, 150f));
        UnitTests.ok("скипетр кинжала не ждёт", !RotationRules.waits(9000f, 150f));

        UnitTests.ok("пороги идут по порядку", RotationRules.woundedShare < RotationRules.shieldedShare
            && RotationRules.shieldedShare < RotationRules.recoveredShare);
        UnitTests.ok("ищут ближе, чем бросают", RotationRules.searchRadius < RotationRules.loseRadius);
        UnitTests.ok("без прибавки ждут меньше, чем всего", RotationRules.stallTicks < RotationRules.maxStay);
        //самый долгий обычный случай: кинжал с 30% под одной новой должен успеть
        UnitTests.ok("одна нова успевает поднять кинжал с 30%",
            (RotationRules.recoveredShare - 0.3f) * 150f / 2.5f * 60f < RotationRules.maxStay);
    }

    private static void near(String name, float actual, float expected){
        UnitTests.ok(name + " (получено " + actual + ", ждали " + expected + ")", Math.abs(actual - expected) < 0.001f);
    }
}
