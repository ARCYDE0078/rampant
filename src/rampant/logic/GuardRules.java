package rampant.logic;

/**
 * Защита своей базы: по постройкам врага бьют - свободные отряды неподалёку ненадолго идут отбиваться.
 * Отвлечь всю волну одним выстрелом по дальнему сараю нельзя: зовут лишь пару ближних отрядов, держат их
 * недолго, а потом команда какое-то время никого не зовёт. Чистая Java - проверяется отдельно от игры.
 */
public final class GuardRules{
    /** Столько попаданий подряд - уже нападение, а не шальной снаряд. */
    public static final int alarmHits = 3;
    /** Попадания реже этого друг с другом не складываются. */
    public static final float window = 60f * 5f;
    /** Отряды зовут не дальше этого (мировые единицы, 60 клеток). */
    public static final float radius = 480f;
    /** И не больше стольких. */
    public static final int maxSquads = 2;
    /** Дальше этого от разбитого (30 клеток) за обидчиком не гоняются - идут к самому разбитому. */
    public static final float leash = 240f;
    /** Столько тишины - и защищать больше нечего. */
    public static final float calm = 60f * 12f;
    /** Дольше этого не обороняются, как бы ни били: иначе волну можно было бы держать за приманкой. */
    public static final float duration = 60f * 30f;
    /** Пауза между вызовами одной команды. */
    public static final float cooldown = 60f * 45f;
    /** Доля своей дальности, на которой защитник останавливается у обидчика. */
    public static final float aimShare = 0.8f;
    /** Обидчика не видно - у разбитого останавливаются на таком расстоянии. */
    public static final float standRadius = 48f;

    private GuardRules(){}

    /**
     * Счёт попаданий после очередного. Разрушенная постройка - тревога сразу.
     *
     * @param before сколько насчитано до этого
     * @param sinceLast сколько тиков прошло с прошлого попадания
     * @return не больше {@link #alarmHits}
     */
    public static int hits(int before, float sinceLast, boolean destroyed){
        if(destroyed) return alarmHits;
        return sinceLast > window ? 1 : Math.min(alarmHits, before + 1);
    }

    /** Пора ли звать: насчитали на тревогу, и бьют до сих пор. */
    public static boolean alarmed(int hits, float sinceLast){
        return hits >= alarmHits && sinceLast <= window;
    }

    /** Пора ли отпускать защитников. */
    public static boolean over(float sinceLast, float sinceCall){
        return sinceLast >= calm || sinceCall >= duration;
    }

    /** Годится ли отряд в защитники: хотя бы половина бойцов должна уметь ударить по обидчику. */
    public static boolean able(int canHit, int fighters){
        return fighters > 0 && canHit * 2 >= fighters;
    }
}
