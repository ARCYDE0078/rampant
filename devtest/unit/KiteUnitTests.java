import rampant.logic.*;

/** Проверки правил обстрела турелей с безопасного расстояния. */
public class KiteUnitTests{
    static void run(){
        //крепость (240) против двойки (160): юнит шириной 13, турель в одну клетку
        float inner = KiteRules.inner(160f, 13f), outer = KiteRules.outer(240f, 8f);
        float stand = KiteRules.stand(240f, 160f, 13f, 8f);
        ok("крепость расстреливает двойку издалека", KiteRules.canSnipe(240f, 160f, 13f, 8f));
        ok("встаёт внутри полосы, вне досягаемости турели", stand > inner && stand < outer
            && inner > KiteRules.danger(160f, 13f) && KiteRules.danger(160f, 13f) > 160f + 13f / 2f);
        ok("против града (235) крепости не хватает дальности", !KiteRules.canSnipe(240f, 235f, 13f, 8f));
        ok("скипетр (216) в дальнобойные не записан, хоть двойку и достаёт", !KiteRules.canSnipe(216f, 160f, 22f, 8f));
        ok("порог дальнобойности - ровно минимальный", KiteRules.canSnipe(KiteRules.minReach, 90f, 13f, 8f)
            && !KiteRules.canSnipe(KiteRules.minReach - 0.1f, 90f, 13f, 8f));
        ok("слишком узкая полоса не годится", KiteRules.canSnipe(250f, 219.5f, 13f, 8f)
            && !KiteRules.canSnipe(250f, 219.7f, 13f, 8f));
        ok("крупную постройку достают с чуть большего расстояния",
            KiteRules.outer(240f, 32f) > KiteRules.outer(240f, 8f));
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
