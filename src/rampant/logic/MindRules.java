package rampant.logic;

/**
 * Уровень ума врага. Сам по себе он растёт вместе с опытом: ранние волны глупы, поздние умеют всё.
 * Настройкой игрок может поставить потолок, чтобы враг не становился невыносимым. Чистая Java.
 */
public final class MindRules{
    /** Номера уровней: новобранцы, бойцы, ветераны, элита (она же «без ограничения»). */
    public static final int unlimited = 3;
    /** До какого опыта (включительно) открыты тактики под этим потолком. */
    private static final float[] caps = {400f, 900f, 1300f, Float.MAX_VALUE};
    /** С какого опыта враг считается дошедшим до уровня. */
    private static final float[] starts = {0f, 500f, 1000f, 1400f};

    private MindRules(){}

    public static float cap(int level){
        return caps[level < 0 ? 0 : level > unlimited ? unlimited : level];
    }

    public static int levelOf(float xp){
        int level = 0;
        while(level < unlimited && xp >= starts[level + 1]) level++;
        return level;
    }
}
