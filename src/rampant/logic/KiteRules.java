package rampant.logic;

/**
 * Как дальнобойный юнит расстреливает турель: с расстояния, где он до неё достаёт, а она до него - нет.
 * Всё в мировых единицах. Чистая Java.
 */
public final class KiteRules{
    /**
     * С какой дальности орудия по земле юнит считается дальнобойным. Берётся число из характеристик
     * оружия, без поправки на то, где оно висит на корпусе: иначе минке и цирс не добирали бы
     * нескольких единиц. Сюда попадают минке, цирс, крепость, брайд, омура, ворон и им подобные;
     * решает число, а не имя, поэтому патчи карт и чужие юниты работают сами.
     */
    public static final float longRange = 220f;
    /** Столько осколков, разлетающихся не уже чем на столько градусов, - это уже разрыв во все стороны. */
    private static final int burstFrags = 5;
    private static final float burstSpread = 180f;
    /**
     * Какая доля полёта осколка прибавляется к дальности. Замер на движке (цирс против настоящих
     * турелей, урон в секунду от лучшего): у «Града» с его дальностью - около 75%, у «Роя» - 60%,
     * у «Спектра» (260) - треть. С этой долей цирсу по силам все три; дальше урона уже крохи.
     * Дальше, чем заставляет турель, он всё равно не отходит (см. stand).
     */
    private static final float burstShare = 0.3f;
    /** Дальнобойный саппорт ради обстрела не уходит от опекаемого дальше этого. */
    public static final float leash = 200f;
    /** Запас с обеих сторон полосы. */
    private static final float gap = 8f;
    /** Уже полоса бесполезна: в ней не удержаться. */
    private static final float minBand = 12f;
    /** Где в полосе вставать: 0 - у самой границы огня турели, 1 - на пределе своей дальности. */
    private static final float depth = 0.6f;
    /** Со скольких мировых единиц сверх своей дальности юнит сворачивает к турели. */
    public static final float approach = 96f;
    /** Столько тиков стрельбы без вреда для турели - и она оставляется в покое... */
    public static final float futileTicks = 60f * 15f;
    /** ...на столько тиков. */
    public static final float banTicks = 60f * 60f;

    private KiteRules(){}

    /** Ближе этого центр юнита уже под огнём турели. */
    public static float danger(float turretRange, float hitSize){
        return turretRange + hitSize / 2f + gap / 2f;
    }

    /** Ближний край полосы. */
    public static float inner(float turretRange, float hitSize){
        return turretRange + hitSize / 2f + gap;
    }

    /** Дальний край полосы: попасть достаточно в край постройки. */
    public static float outer(float reach, float buildSize){
        return reach + buildSize / 2f - gap;
    }

    public static boolean longRange(float gunRange){
        return gunRange >= longRange;
    }

    /** На сколько осколки снаряда достают дальше него самого; 0 - снаряд не из разрывных. */
    public static float burst(int frags, float spread, float fragRange){
        return frags >= burstFrags && spread >= burstSpread ? fragRange * burstShare : 0f;
    }

    /** Остаётся ли между огнём турели и своей дальностью (вместе с осколками) место, где можно стоять. */
    public static boolean canSnipe(float reach, float turretRange, float hitSize, float buildSize){
        return outer(reach, buildSize) - inner(turretRange, hitSize) >= minBand;
    }

    /**
     * На каком расстоянии от турели вставать. Дальше самих снарядов без нужды не уходят: там достают
     * одни осколки, и урон падает. Заставить может только сама турель.
     *
     * @param reach дальность вместе с осколками
     * @param direct дальность самих снарядов; у юнита без осколков равна reach
     */
    public static float stand(float reach, float direct, float turretRange, float hitSize, float buildSize){
        float inner = inner(turretRange, hitSize);
        float stand = inner + (outer(reach, buildSize) - inner) * depth;
        return Math.min(stand, Math.max(outer(direct, buildSize), inner + minBand / 2f));
    }
}
