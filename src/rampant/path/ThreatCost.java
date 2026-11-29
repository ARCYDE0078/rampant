package rampant.path;

/**
 * Во что ИИ оценивает дорогу под огнём. Чистая Java.
 * <p>
 * Обычная свободная клетка стоит 1 (как в игре), всё умножено на {@link #scale}, чтобы мелкие скидки
 * не терялись в целых числах. Штраф за огонь растёт с уроном в секунду и упирается в потолок: под
 * очень плотным огнём клетка не становится «бесконечно плохой», и юнит всё же пойдёт напролом,
 * если обход слишком длинный.
 */
public final class ThreatCost{
    public static final int scale = 8;

    /** Классы живучести: мелочь боится любой турели, а гиганту одна двойная турель не помеха. */
    public static final int light = 0, medium = 1, heavy = 2, classes = 3;

    /** Во сколько обычных клеток обходится самая опасная клетка: на земле и в воздухе. */
    public static final float groundMax = 20f, airMax = 12f;

    private ThreatCost(){}

    public static int toughness(float maxHealth){
        return maxHealth < 500f ? light : maxHealth < 5000f ? medium : heavy;
    }

    /** Урон в секунду, при котором штраф составляет около 63% потолка. */
    public static float dpsRef(int toughness){
        return toughness == light ? 80f : toughness == medium ? 300f : 3000f;
    }

    /** Насколько плотный это огонь для такой живучести: 0 - спокойно, около 1 - хуже некуда. */
    public static float share(float dps, int toughness){
        if(!(dps > 0f)) return 0f;
        return (float)(1.0 - Math.exp(-dps / dpsRef(toughness)));
    }

    /** Во сколько обычных клеток обходится клетка с миной: по классам живучести. */
    private static final float[] mineTiles = {16f, 10f, 3f};

    /** Добавка за разведанную мину (уже умноженная на scale): конечная, сквозь сплошное поле всё равно идут. */
    public static int minePenalty(int toughness){
        return Math.round(mineTiles[toughness] * scale);
    }

    /** Столько игра берёт за каждую единицу «прочности» постройки на клетке (здоровье / 40). */
    private static final int gameWall = 5;
    /** А мы - по классам живучести: гигант ломает стены быстрее мелочи. */
    private static final float[] wallTiles = {0.6f, 0.4f, 0.2f};

    /**
     * Во сколько лишних тайлов пути обходится пролом клетки такой прочности: это время, пока её
     * ломают. Игра берёт за стену столько, что пара стен выходит дороже дороги под огнём турелей.
     */
    public static int wallDelay(int health, int toughness){
        return Math.round(health * wallTiles[toughness]);
    }

    /** Игровая цена клетки, в которой вместо игровой оценки стены - наша. */
    public static int wallCost(int gameCost, int health, int toughness){
        return gameCost - health * gameWall + wallDelay(health, toughness);
    }

    /** Добавка к стоимости клетки (уже умноженная на scale). */
    public static int penalty(float dps, int toughness, float max){
        return Math.round(max * scale * share(dps, toughness));
    }
}
