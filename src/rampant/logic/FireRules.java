package rampant.logic;

/**
 * Урон турели в секунду. Оценка самой игры забывает про охлаждение и скорострельность боеприпаса,
 * лучевые турели считает без пауз между лучами, а у составного узора видит лишь часть снарядов.
 * Здесь только арифметика - числа из игры собирает разведка. Чистая Java.
 */
public final class FireRules{
    private static final float ticksPerSecond = 60f;

    private FireRules(){}

    /**
     * Во сколько раз охлаждение ускоряет перезарядку.
     *
     * @param used сколько охладителя уходит за тик на единицу скорости турели, с поправкой на то, сколько его есть
     */
    public static float coolantBoost(float used, float heatCapacity, float coolantMultiplier){
        float extra = used * heatCapacity * coolantMultiplier;
        return extra > 0f ? 1f + extra : 1f;
    }

    /** Какую часть положенного охладителя турель получит из того, что у неё в баке. */
    public static float tankShare(float tank, float wantedPerTick){
        if(!(wantedPerTick > 0f)) return 1f;
        return Math.max(0f, Math.min(1f, tank / wantedPerTick));
    }

    /**
     * Залпов в секунду. За тик перезарядка продвигается на perTick из reload, остаток переходит на
     * следующий залп, но чаще раза в тик турель не стреляет.
     */
    public static float volleys(float reload, float perTick){
        if(!(perTick > 0f)) return 0f;
        return reload > perTick ? ticksPerSecond * perTick / reload : ticksPerSecond;
    }

    /** Какую долю времени горит луч, после которого турель столько-то тиков остывает. */
    public static float duty(float beamTicks, float coolTicks){
        if(!(beamTicks > 0f)) return 0f;
        if(!(coolTicks > 0f)) return 1f;
        //бесконечное остывание - луча больше не будет
        return coolTicks < Float.MAX_VALUE ? beamTicks / (beamTicks + coolTicks) : 0f;
    }
}
