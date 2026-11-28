package rampant.logic;

/**
 * Как дальнобойные снимают силовой щит. Снаряд, долетевший до купола, гасится и тратит его
 * прочность (считается только прямой урон: погашенный не взрывается), а щит тем временем
 * восстанавливается - поэтому за него берутся только вместе, когда общий огонь это перекрывает.
 * Всё в мировых единицах. Чистая Java.
 */
public final class ShieldRules{
    /** Во сколько раз общий огонь должен превышать восстановление, чтобы за щит браться... */
    public static final float margin = 1.25f;
    /** Радиус вписанного круга шестиугольного купола в долях описанного. */
    public static final float inradius = 0.866f;
    /** Запас до предела дальности. */
    private static final float gap = 8f;
    /** Где вставать, в долях своей дальности от купола (или от самого проектора). */
    private static final float depth = 0.75f;
    /** Заявка стрелка действует столько тиков: решения принимаются раз в полсекунды. */
    public static final float offerTicks = 90f;

    private ShieldRules(){}

    /**
     * Сколько прочности щит возвращает в секунду.
     *
     * @param heatCapacity теплоёмкость охлаждающей жидкости; меньше нуля - охлаждения нет
     */
    public static float regen(float cooldownNormal, float cooldownLiquid, float heatCapacity, float timeScale){
        float scale = cooldownNormal;
        if(heatCapacity >= 0f) scale *= cooldownLiquid * (1f + (heatCapacity - 0.4f) * 0.9f);
        return scale * timeScale * 60f;
    }

    /**
     * Стоит ли браться.
     *
     * @param engaged уже бьём: бросаем, только когда огонь перестал перекрывать восстановление вовсе
     */
    public static boolean enough(float power, float regen, boolean engaged){
        return power > 0f && power >= regen * (engaged ? 1f : margin);
    }

    /** Дальше этого от середины щита снаряды до купола не долетают. */
    public static float breakOuter(float reach, float radius){
        return radius * inradius + reach - gap;
    }

    /** Где вставать, чтобы бить по куполу. */
    public static float breakStand(float reach, float radius){
        return radius * inradius + Math.max(0f, reach - gap) * depth;
    }

    /** Дальше этого от середины сам проектор не достать. */
    public static float directOuter(float reach, float size){
        return reach + size / 2f - gap;
    }

    public static float directStand(float reach, float size){
        return size / 2f + Math.max(0f, reach - gap) * depth;
    }
}
