import rampant.logic.*;

/** Проверки арифметики щитоносцев. Щит в проверках - как у Текты. */
public class VanguardUnitTests{
    static void run(){
        who();
        broken();
        places();
        tactic();
    }

    private static void who(){
        ok("щит Текты спереди и годится", VanguardRules.front(2500f, 82f, 0f));
        ok("без заряда щита нет", !VanguardRules.front(0f, 82f, 0f));
        ok("узкая полоска щитом не считается", !VanguardRules.front(2500f, VanguardRules.minArc - 1f, 0f));
        ok("щит на спине - не передовой", !VanguardRules.front(2500f, 82f, 180f));
        ok("щит сбоку - тоже", !VanguardRules.front(2500f, 82f, 90f));
        ok("чуть сдвинутый всё ещё прикрывает лоб", VanguardRules.front(2500f, 82f, 30f));
        ok("угол через круг приводится", VanguardRules.front(2500f, 82f, 360f) && VanguardRules.front(2500f, 82f, -20f));
        ok("круговой щит прикрывает и лоб", VanguardRules.front(100f, 360f, 0f));
    }

    private static void broken(){
        float max = 2500f, back = max * VanguardRules.restoreShare;
        ok("целый щит не сбит", !VanguardRules.down(false, max, max));
        ok("почти кончившийся ещё держит", !VanguardRules.down(false, 1f, max));
        ok("кончился - сбит", VanguardRules.down(false, 0f, max));
        ok("ушёл в минус - сбит", VanguardRules.down(false, -300f, max));
        ok("набрал немного - вперёд ещё рано", VanguardRules.down(true, back - 1f, max));
        ok("набрал достаточно - снова вперёд", !VanguardRules.down(true, back, max));
    }

    private static void places(){
        ok("щитоносец чуть впереди - никого не ждёт", !VanguardRules.tooFar(50, 50 - VanguardRules.leadSteps));
        ok("слишком оторвался - ждёт", VanguardRules.tooFar(60, 60 - VanguardRules.leadSteps - 1));
        ok("идущий позади своих их не ждёт", !VanguardRules.tooFar(30, 40));

        ok("щит впереди на нужное - идём", VanguardRules.ahead(40 - VanguardRules.frontSteps, 40));
        ok("вровень - пропускаем вперёд", !VanguardRules.ahead(40, 40));
        ok("щит позади - тем более", !VanguardRules.ahead(45, 40));

        int tail = 50;
        ok("впереди самого заднего - отходим",
            VanguardRules.rear(tail - 5, tail) == VanguardRules.Rear.fallBack);
        ok("вровень с ним - ещё отходим", VanguardRules.rear(tail, tail) == VanguardRules.Rear.fallBack);
        ok("за спиной - стоим",
            VanguardRules.rear(tail + VanguardRules.rearSteps, tail) == VanguardRules.Rear.stay);
        ok("чуть отстали - тоже стоим, не дёргаясь", VanguardRules.rear(
            tail + VanguardRules.rearSteps + VanguardRules.slackSteps, tail) == VanguardRules.Rear.stay);
        ok("отстали далеко - догоняем дорогой", VanguardRules.rear(
            tail + VanguardRules.rearSteps + VanguardRules.slackSteps + 1, tail) == VanguardRules.Rear.follow);
        ok("ждущие не стоят совсем: застрявшими и мёртвым грузом не станут", VanguardRules.slowPace > 0f);

        ok("пока щит сбит, Меруй не обгоняет Тексту в скорости",
            Math.abs(VanguardRules.matching(0.6f, 0.72f) * 0.72f - 0.6f) < 0.001f);
        ok("кто медленнее щитоносца, идёт как шёл", VanguardRules.matching(0.6f, 0.5f) == 1f
            && VanguardRules.matching(0.6f, 0.6f) == 1f);
        ok("ради совсем медленного щитоносца не ползут", VanguardRules.matching(0.1f, 2f) == VanguardRules.slowPace);
    }

    private static void tactic(){
        ok("открывается после перелётов и раньше удара по энергии",
            Tactic.novaFlight.threshold < Tactic.vanguard.threshold
            && Tactic.vanguard.threshold < Tactic.powerStrike.threshold);
        ok("написана и открывается на своём пороге", Tactic.vanguard.ready
            && !Tactic.vanguard.unlockedAt(Tactic.vanguard.threshold - 1f)
            && Tactic.vanguard.unlockedAt(Tactic.vanguard.threshold));
    }

    private static void ok(String name, boolean value){
        UnitTests.ok("щитоносцы: " + name, value);
    }
}
