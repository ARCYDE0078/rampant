import rampant.logic.*;

/** Проверки правил резки подвоза. Дальности - как у Меруя, Крепости и Минке. */
public class CutUnitTests{
    static void run(){
        who();
        choice();
        permission();
        tactic();
    }

    private static void who(){
        ok("Мерую до турелей не достать - режет подвоз", CutRules.eligible(true, false, 138f));
        ok("Крепость достаёт издалека - ей хватает самих турелей", !CutRules.eligible(true, false, 240f));
        ok("стреляющий прямой наводкой не режет", !CutRules.eligible(false, false, 138f));
        ok("бьющий и по воздуху не режет", !CutRules.eligible(true, true, 138f));
        ok("без орудия по земле нечем", !CutRules.eligible(true, false, 0f));
        ok("граница - та же, что у расстрела издалека", !CutRules.eligible(true, false, KiteRules.longRange)
            && CutRules.eligible(true, false, KiteRules.longRange - 1f));
    }

    private static void choice(){
        ok("ближний участок лучше дальнего", CutRules.score(10f, 0f, 3) < CutRules.score(60f, 0f, 3));
        ok("из равных - тот, что ближе к турели", CutRules.score(40f, 0f, 1) < CutRules.score(40f, 0f, 6));
        ok("тихое место стоит крюка", CutRules.score(90f, 0f, 4) < CutRules.score(10f, 60f, 4));
        ok("но не через полкарты из-за пустяка", CutRules.score(10f, 5f, 4) < CutRules.score(90f, 0f, 4));
        ok("место стрельбы в пределах дальности", CutRules.standShare > 0f && CutRules.standShare < 1f);
    }

    private static void permission(){
        ok("бить с места можно всегда", CutRules.mayGo(false, true, true, false, true));
        ok("пока отряд копится, от него не уходят", !CutRules.mayGo(true, true, false, false, true));
        ok("копящийся перед огнём в одиночку под него не лезет", !CutRules.mayGo(true, false, true, false, true));
        ok("но по тихому месту ходит свободно", CutRules.mayGo(true, false, false, false, true));
        ok("уже под огнём - ждать нечего", CutRules.mayGo(true, false, true, true, true));
        ok("некому копиться - идёт сам", CutRules.mayGo(true, false, true, false, false));
    }

    private static void tactic(){
        ok("резка открывается после десанта", Tactic.cutSupply.threshold > Tactic.airdrop.threshold);
        ok("и раньше дразнилок", Tactic.cutSupply.threshold < Tactic.tease.threshold);
        ok("ветеранам она доступна", Tactic.cutSupply.threshold <= MindRules.cap(2));
        ok("бойцам - ещё нет", Tactic.cutSupply.threshold > MindRules.cap(1));
    }

    private static void ok(String name, boolean passed){
        UnitTests.ok(name, passed);
    }
}
