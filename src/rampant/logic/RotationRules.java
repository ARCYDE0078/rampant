package rampant.logic;

/** Смена передовой: кто отходит к лекарю и когда возвращается. Чистая Java - проверяется отдельно от игры. */
public final class RotationRules{
    /** Раненый - у кого здоровья вместе со щитом меньше этой доли. */
    public static final float woundedShare = 0.4f;
    /** С этой долей пора возвращаться в бой. */
    public static final float recoveredShare = 0.75f;
    /** Под щитом большего ждать нечего: щит полон, и доля уже на столько выше порога раненого. */
    public static final float shieldedShare = woundedShare + 0.1f;
    /** Лечащий годится, если поднимет от порога раненого до выздоровления не дольше этого (секунды). */
    public static final float maxHealSeconds = 60f;
    /** Щитовой годится, если его щит - хотя бы такая доля здоровья раненого. */
    public static final float minShieldShare = 0.2f;
    /** Лекаря ищут не дальше этого (мировые единицы, 30 клеток), выбранного бросают, когда он дальше loseRadius. */
    public static final float searchRadius = 240f, loseRadius = 360f;
    /** Дольше этого не лечатся: атака столько не ждёт. Одна нова поднимает кинжал с 30% за 27 секунд. */
    public static final float maxStay = 60f * 40f;
    /** Столько тиков без прибавки - значит, помощь не доходит или бьют сильнее, чем лечат. */
    public static final float stallTicks = 60f * 12f;
    /** Прибавка меньше этой доли не в счёт. */
    public static final float progressStep = 0.01f;
    /** После неудачи снова не отходят столько тиков. */
    public static final float cooldown = 60f * 45f;
    /** Лекарь, крепче раненого во столько раз, сам и есть передовая: никого не дожидается. */
    public static final float tankRatio = 3f;

    private RotationRules(){}

    /** Доля здоровья вместе со щитом. Сбитое силовое поле уходит в минус - это не раны. */
    public static float share(float health, float shield, float maxHealth){
        return maxHealth > 0f ? (health + Math.max(0f, shield)) / maxHealth : 1f;
    }

    public static boolean wounded(float share){
        return share < woundedShare;
    }

    /**
     * Есть ли смысл отходить к такому лекарю.
     *
     * @param healPerSecond сколько здоровья в секунду он восстанавливает этому раненому
     * @param shieldMax     до какого щита он его доводит
     */
    public static boolean useful(float healPerSecond, float shieldMax, float maxHealth){
        if(healPerSecond > 0f && (recoveredShare - woundedShare) * maxHealth <= healPerSecond * maxHealSeconds) return true;
        return shieldMax > 0f && shieldMax >= minShieldShare * maxHealth;
    }

    /** @param shielded щит от этого лекаря уже полон */
    public static boolean recovered(float share, boolean shielded){
        return share >= recoveredShare || (shielded && share >= shieldedShare);
    }

    /** Стоит ли лекарю дожидаться раненого, а не идти дальше. */
    public static boolean waits(float medicHealth, float patientHealth){
        return medicHealth < patientHealth * tankRatio;
    }
}
