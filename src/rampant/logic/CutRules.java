package rampant.logic;

/**
 * Резка подвоза. Навесной артиллерии, не достающей до тяжёлых турелей из-за их радиуса, выгоднее
 * ломать не сами турели, а то, по чему к ним идут патроны и жидкость: конвейеры, трубы, мосты. Они
 * тонкие, тянутся далеко за огонь, а без них турель замолкает. Всё в мировых единицах. Чистая Java.
 */
public final class CutRules{
    /** Со скольких мировых единиц сверх своей дальности юнит сворачивает к подвозу. */
    public static final float approach = 160f;
    /** Где вставать, чтобы ломать: доля своей дальности. */
    public static final float standShare = 0.85f;
    /** Чего стоит каждое звено до турели: у самой турели резать вернее, дальше груз может идти в обход. */
    public static final float depthCost = 5f;
    /** Чего стоит единица урона в секунду там, где придётся стоять и идти, в мировых единицах пути. */
    public static final float dangerCost = 2f;
    /** Сколько ближайших участков примерять за одно решение. */
    public static final int candidates = 24;

    private CutRules(){}

    /**
     * Режет ли подвоз такой юнит: бьёт только навесным по земле и не дотягивается до турелей издалека
     * (кто дотягивается, тот расстреливает сами турели). В игре это меруй; решают числа, а не имя.
     *
     * @param lobsOnly всё, чем он бьёт по земле, - навесные взрывающиеся снаряды
     * @param gunRange самая большая дальность орудия по земле
     */
    public static boolean eligible(boolean lobsOnly, boolean hitsAir, float gunRange){
        return lobsOnly && !hitsAir && gunRange > 0f && !KiteRules.longRange(gunRange);
    }

    /**
     * Чем меньше, тем лучше участок.
     *
     * @param walk сколько до места стрельбы
     * @param dps самый сильный огонь на пути туда и на самом месте
     * @param depth звеньев до турели, начиная с 1
     */
    public static float score(float walk, float dps, int depth){
        return walk + dps * dangerCost + depth * depthCost;
    }

    /**
     * Можно ли идти резать. С места бить можно всегда; под опасный огонь в одиночку не лезут, пока
     * отряд копится или ещё только будет копиться перед ним.
     *
     * @param walking до места стрельбы надо идти
     * @param gathering отряд сейчас копится перед огнём
     * @param risky на пути туда или на самом месте огонь опасный
     * @param underFire опасно уже там, где юнит стоит
     * @param rallies юнит в отряде, который перед огнём собирается вместе
     */
    public static boolean mayGo(boolean walking, boolean gathering, boolean risky, boolean underFire, boolean rallies){
        if(!walking) return true;
        if(gathering) return false;
        return !risky || underFire || !rallies;
    }
}
