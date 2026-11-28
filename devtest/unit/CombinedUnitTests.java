import rampant.logic.*;
import rampant.logic.CombinedRules.*;

/** Проверки правил совместного удара: кто занимает турели и кого стоит ждать. */
public class CombinedUnitTests{
    static void run(){
        ok("идущие, ударившие и идущие до конца занимают турели", CombinedRules.busying(Stage.marching, 0f)
            && CombinedRules.busying(Stage.striking, 30f) && CombinedRules.busying(Stage.doomed, CombinedRules.fresh));
        ok("копящиеся - нет, даже задетые огнём", !CombinedRules.busying(Stage.gathering, 0f)
            && !CombinedRules.busying(Stage.gathered, 0f));
        ok("давно вышедшие из-под огня - тоже", !CombinedRules.busying(Stage.striking, CombinedRules.fresh + 1f));
        ok("авиация ждёт наземных, пока те не под огнём", CombinedRules.worthWaiting(true, Stage.marching)
            && CombinedRules.worthWaiting(true, Stage.gathering) && CombinedRules.worthWaiting(true, Stage.gathered)
            && CombinedRules.worthWaiting(true, Stage.striking) && !CombinedRules.worthWaiting(true, Stage.doomed));
        ok("наземные ждут авиацию, пока она в пути или собирается", CombinedRules.worthWaiting(false, Stage.marching)
            && CombinedRules.worthWaiting(false, Stage.gathering));
        ok("а собравшуюся или ударившую - нет", !CombinedRules.worthWaiting(false, Stage.gathered)
            && !CombinedRules.worthWaiting(false, Stage.striking) && !CombinedRules.worthWaiting(false, Stage.doomed));

        //не бывает так, чтобы обе собравшиеся половины ждали друг друга
        ok("взаимного ожидания нет", !CombinedRules.worthWaiting(false, Stage.gathered));
        ok("тактика открывается после клещей и раньше строя", Tactic.pincers.threshold < Tactic.combined.threshold
            && Tactic.combined.threshold < Tactic.spread.threshold);
    }

    private static void ok(String name, boolean value){
        UnitTests.ok("вместе: " + name, value);
    }
}
