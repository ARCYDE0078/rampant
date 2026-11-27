package rampant.squad;

/** Кого саппорту прикрывать. Чистая Java. */
public final class Anchoring{
    /** Дальше этого опекаемого не ищут: саппорт всё равно не догонит (мировые единицы, 60 клеток). */
    public static final float searchRadius = 480f;
    /**
     * Опекаемый должен быть крепче саппорта во столько раз. Заодно это не даёт двум саппортам ходить
     * друг за другом по кругу.
     */
    public static final float strongerRatio = 1.2f;
    /** Уже выбранного меняют, только если другой лучше во столько раз. */
    public static final float switchRatio = 1.5f;
    private static final float halfDistance = 320f;

    private Anchoring(){}

    public static boolean strongEnough(float anchorHealth, float supportHealth){
        return anchorHealth >= supportHealth * strongerRatio;
    }

    /**
     * @param health   здоровье кандидата: крепкие важнее
     * @param others   сколько саппортов у него уже есть: помощь делится между всеми
     * @param distance расстояние до него
     */
    public static float score(float health, int others, float distance){
        float far = distance / halfDistance;
        return health / (1 + others) / (1f + far * far);
    }
}
