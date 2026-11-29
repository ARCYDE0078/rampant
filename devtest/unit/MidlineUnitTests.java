import rampant.logic.*;

/** Проверки правил середины строя. Числа - Клероя, Антикуса, Тексты, Меруя, Крепости и Колларуса. */
public class MidlineUnitTests{
    static void run(){
        who();
        shelter();
        order();
        cover();
        tactic();
    }

    private static void who(){
        ok("сбивающий снаряды идёт в середине", MidlineRules.member(false, 100f, 140f));
        ok("антикус бьёт из-за спин", MidlineRules.member(false, 0f, 334f));
        ok("крепости и тексте такой дальности не хватает",
            !MidlineRules.member(false, 0f, 240f) && !MidlineRules.member(false, 0f, 231f));
        ok("меруй идёт обычным порядком", !MidlineRules.member(false, 0f, 138f));
        ok("летунов строй не касается", !MidlineRules.member(true, 100f, 334f));
        ok("граница - та же, что у осады с воздуха",
            MidlineRules.member(false, 0f, PerimeterRules.standoffReach)
                && !MidlineRules.member(false, 0f, PerimeterRules.standoffReach - 1f));
    }

    private static void shelter(){
        ok("за текстой прячется кто угодно из середины", MidlineRules.guarded(6500f, 1100f)
            && MidlineRules.guarded(6500f, 2700f));
        ok("двух меруев клерою хватает", MidlineRules.guarded(1360f, 1100f));
        ok("а антикусу - нет", !MidlineRules.guarded(1360f, 2700f));
        ok("колларусу за такими не спрятаться", !MidlineRules.guarded(6500f + 1360f, 18000f));
        ok("без передних идёт сам", !MidlineRules.guarded(0f, 1100f));
    }

    private static void order(){
        ok("впереди - тот, кто ближе к цели на пару шагов",
            MidlineRules.ahead(10, 10 + MidlineRules.frontSteps)
                && !MidlineRules.ahead(10, 10 + MidlineRules.frontSteps - 1));
        ok("из четырёх передних двоих впереди довольно", MidlineRules.placed(2, 4));
        ok("а одного - мало", !MidlineRules.placed(1, 4));
        ok("из трёх нужны двое", MidlineRules.placed(2, 3) && !MidlineRules.placed(1, 3));
        ok("один передний должен пройти вперёд", MidlineRules.placed(1, 1) && !MidlineRules.placed(0, 1));
        ok("некого пропускать - идёт дальше", MidlineRules.placed(0, 0));
        ok("пропуская, не встаёт", MidlineRules.slowPace > 0f && MidlineRules.slowPace < 1f);
    }

    private static void cover(){
        int steps = MidlineRules.coverSteps(100f);
        ok("орудие клероя прикрывает на несколько шагов вперёд, но не на весь свой радиус",
            steps > MidlineRules.frontSteps && steps * 8f < 100f);
        ok("отставший в этих пределах ещё прикрывает", MidlineRules.covers(20 + steps, 20, 100f));
        ok("дальше - уже нет", !MidlineRules.covers(21 + steps, 20, 100f));
        ok("тот, кто с орудием впереди, ждать себя не заставляет", MidlineRules.covers(5, 20, 100f));
        ok("пропущенный вперёд ещё под прикрытием", MidlineRules.covers(20, 20 - MidlineRules.frontSteps, 100f));
        ok("у крошечного орудия прикрытие всё равно шире строя", MidlineRules.coverSteps(8f) > MidlineRules.frontSteps);
    }

    private static void tactic(){
        ok("середина строя открывается сразу за щитоносцами",
            Tactic.midline.threshold > Tactic.vanguard.threshold
                && Tactic.midline.threshold < Tactic.powerStrike.threshold);
        ok("ветеранам она доступна", Tactic.midline.threshold <= MindRules.cap(2));
        ok("бойцам - ещё нет", Tactic.midline.threshold > MindRules.cap(1));
    }

    private static void ok(String name, boolean passed){
        UnitTests.ok(name, passed);
    }
}
