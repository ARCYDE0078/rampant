package rampant.logic;

/**
 * Как дальнобойный юнит расстреливает турель: с расстояния, где он до неё достаёт, а она до него - нет.
 * Всё в мировых единицах. Чистая Java.
 */
public final class KiteRules{
    /**
     * С какой дальности по земле юнит считается дальнобойным. Сюда попадают крепость, брайд, омура,
     * ворон и им подобные; решает число, а не имя, поэтому патчи карт и чужие юниты работают сами.
     */
    public static final float minReach = 220f;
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

    public static boolean canSnipe(float reach, float turretRange, float hitSize, float buildSize){
        return reach >= minReach && outer(reach, buildSize) - inner(turretRange, hitSize) >= minBand;
    }

    /** На каком расстоянии от турели вставать. */
    public static float stand(float reach, float turretRange, float hitSize, float buildSize){
        float inner = inner(turretRange, hitSize);
        return inner + (outer(reach, buildSize) - inner) * depth;
    }
}
