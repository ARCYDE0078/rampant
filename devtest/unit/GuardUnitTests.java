import rampant.logic.*;

/** Проверки правил защиты своей базы. */
public class GuardUnitTests{
    static void run(){
        int hits = GuardRules.hits(0, 1e6f, false);
        ok("один выстрел - ещё не тревога", hits == 1 && !GuardRules.alarmed(hits, 0f));
        for(int i = 1; i < GuardRules.alarmHits; i++) hits = GuardRules.hits(hits, 30f, false);
        ok("несколько подряд - тревога", GuardRules.alarmed(hits, 0f));
        ok("счёт не растёт без конца", GuardRules.hits(hits, 0f, false) == GuardRules.alarmHits);
        ok("редкие попадания не складываются", GuardRules.hits(hits, GuardRules.window + 1f, false) == 1);
        ok("разрушенная постройка - тревога сразу", GuardRules.alarmed(GuardRules.hits(0, 1e6f, true), 0f));
        ok("давно прекратившийся обстрел никого не зовёт", !GuardRules.alarmed(hits, GuardRules.window + 1f));

        ok("пока бьют и срок не вышел, защищают", !GuardRules.over(GuardRules.calm - 1f, GuardRules.duration - 1f));
        ok("стихло - расходятся", GuardRules.over(GuardRules.calm, 0f));
        ok("срок вышел - расходятся, даже если бьют", GuardRules.over(0f, GuardRules.duration));
        ok("между вызовами передышка длиннее самой защиты: приманкой волну не удержать",
            GuardRules.cooldown > GuardRules.duration);

        ok("половины бойцов, достающих обидчика, достаточно", GuardRules.able(2, 4) && !GuardRules.able(1, 4));
        ok("отряд без бойцов не зовут", !GuardRules.able(0, 0));
        ok("тактика открывается после общего прорыва и раньше памяти",
            Tactic.callBreach.threshold < Tactic.guard.threshold && Tactic.guard.threshold < Tactic.memory.threshold);
    }

    private static void ok(String name, boolean value){
        UnitTests.ok("защита: " + name, value);
    }
}
