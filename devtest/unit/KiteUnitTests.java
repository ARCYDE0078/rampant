import rampant.logic.*;

/** Проверки правил обстрела турелей с безопасного расстояния. */
public class KiteUnitTests{
    static void run(){
        //крепость (240) против двойки (160): юнит шириной 13, турель в одну клетку
        float inner = KiteRules.inner(160f, 13f), outer = KiteRules.outer(240f, 8f);
        float stand = KiteRules.stand(240f, 240f, 160f, 13f, 8f);
        ok("крепость расстреливает двойку издалека", KiteRules.canSnipe(240f, 160f, 13f, 8f));
        ok("встаёт внутри полосы, вне досягаемости турели", stand > inner && stand < outer
            && inner > KiteRules.danger(160f, 13f) && KiteRules.danger(160f, 13f) > 160f + 13f / 2f);
        ok("без осколков встаёт в глубине полосы", stand == inner + (outer - inner) * 0.6f);
        ok("против града (235) крепости не хватает дальности", !KiteRules.canSnipe(240f, 235f, 13f, 8f));
        ok("слишком узкая полоса не годится", KiteRules.canSnipe(250f, 219.5f, 13f, 8f)
            && !KiteRules.canSnipe(250f, 219.7f, 13f, 8f));
        ok("крупную постройку достают с чуть большего расстояния",
            KiteRules.outer(240f, 32f) > KiteRules.outer(240f, 8f));

        ok("дальнобойные: минке (220.5) и цирс (225) - да, скипетр (216) - нет",
            KiteRules.longRange(220.5f) && KiteRules.longRange(225f) && !KiteRules.longRange(216f));
        ok("порог дальнобойности - ровно 220", KiteRules.longRange(220f) && !KiteRules.longRange(219.9f));

        ok("осколки во все стороны удлиняют дальность на 0.3 полёта осколка",
            Math.abs(KiteRules.burst(7, 360f, 234f) - 70.2f) < 0.001f
            && Math.abs(KiteRules.burst(5, 180f, 100f) - 30f) < 0.001f);
        ok("пара осколков или узкий пучок дальности не добавляют", KiteRules.burst(4, 360f, 234f) == 0f
            && KiteRules.burst(5, 179f, 100f) == 0f && KiteRules.burst(3, 30f, 200f) == 0f);

        //цирс: сами снаряды 215.5, с осколками 285.7; юнит шириной 20
        float direct = 215.5f, frags = direct + KiteRules.burst(7, 360f, 234f);
        float duo = KiteRules.stand(frags, direct, 160f, 20f, 8f);
        ok("двойку цирс бьёт самими снарядами и дальше них не отходит",
            duo == KiteRules.outer(direct, 8f) && duo > KiteRules.inner(160f, 20f));
        //«Град» (235, одна клетка), «Рой» (240, две) и «Спектр» (260, четыре)
        ok("град, рой и спектр цирсу по силам только с осколками",
            !KiteRules.canSnipe(direct, 235f, 20f, 8f) && KiteRules.canSnipe(frags, 235f, 20f, 8f)
            && !KiteRules.canSnipe(direct, 240f, 20f, 16f) && KiteRules.canSnipe(frags, 240f, 20f, 16f)
            && !KiteRules.canSnipe(direct, 260f, 20f, 32f) && KiteRules.canSnipe(frags, 260f, 20f, 32f));
        ok("а «Рябь» (290) - уже нет", !KiteRules.canSnipe(frags, 290f, 20f, 24f));
        float hail = KiteRules.stand(frags, direct, 235f, 20f, 8f);
        ok("против них встаёт у самого края огня турели", hail == KiteRules.inner(235f, 20f) + 6f
            && hail > KiteRules.outer(direct, 8f));
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
