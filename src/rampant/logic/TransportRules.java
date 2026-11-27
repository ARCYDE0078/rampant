package rampant.logic;

import rampant.intel.*;
import rampant.path.*;

/**
 * Воздушный транспорт: кого носитель берёт, когда везёт и когда высаживает. Чистая Java.
 * <p>
 * Носитель сперва набирает груз (в первую очередь пауков), потом летит по самой тихой воздушной дороге
 * и высаживает всех у цели. Раньше - только если сам еле жив или дорога впереди для него смертельна:
 * вместе с носителем пропадает и всё, что он несёт.
 */
public final class TransportRules{
    /** Где искать первого пассажира и следующих (мировые единицы). */
    public static final float searchRadius = 480f, nextRadius = 200f;
    /** Столько после первого пассажира ещё добираем, и столько гоняемся за тем, кого взять не выходит. */
    public static final float loadTicks = 480f, chaseTicks = 900f;
    /** Как часто искать пассажира и как часто высаживать следующего. */
    public static final float searchTicks = 30f, dropEveryTicks = 12f;
    /**
     * Столько ищем клетку с дорогой до цели. Не нашлась (скажем, ядро на острове) - ставим на любую
     * безопасную: вечно носимый груз не дал бы кончиться волне.
     */
    public static final float patienceTicks = 600f;
    /** После высадки носитель отдыхает, а высаженного никто не подбирает - иначе возили бы по кругу. */
    public static final float cooldownTicks = 1200f, rideCooldownTicks = 3600f;
    /** Ниже этой доли здоровья груз высаживается немедленно; а чтобы брать новый, нужна вторая доля. */
    public static final float woundedShare = 0.35f, startShare = 0.6f;
    /** Пешком пассажиру должно оставаться не меньше стольких тайлов, иначе незачем его и поднимать. */
    public static final float minHaulTiles = 40f;
    /** Где высаживать: не ближе этого и не дальше самой большой дальности среди груза с запасом. */
    private static final float dropMin = 176f, dropMax = 320f, dropMargin = 24f;
    /** Такая доля здоровья в ожидаемом уроне - дорогу не пережить. */
    private static final float doomShare = 0.8f;
    /** Огонь должен начинаться не дальше стольких крупных клеток: пока он далеко, летим дальше. */
    private static final int doomSoonCells = 3;
    private static final int maxSteps = 1500;
    private static final float diagonal = 1.4142f;
    /** Паук всегда важнее любого другого; среди равных важнее крупный, потом близкий. */
    private static final float spiderBonus = 10000f, distanceCost = 0.5f;
    /** Добавка к стоимости клетки, с которой дорога идёт через глубокую воду (см. FlightRules). */
    public static final int deepStep = 6000 * ThreatCost.scale * 3 / 4;

    private TransportRules(){}

    /** Насколько хочется взять этого пассажира: чем больше, тем лучше. */
    public static float score(boolean spider, float hitSize, float distance){
        return (spider ? spiderBonus : 0f) + hitSize * hitSize - distance * distanceCost;
    }

    public static boolean wounded(float health, float maxHealth){
        return health < maxHealth * woundedShare;
    }

    /** Достаточно ли цел, чтобы брать новый груз. */
    public static boolean fitToStart(float health, float maxHealth){
        return health >= maxHealth * startShare;
    }

    /** За столько до цели (мировые единицы от края постройки) высаживаем груз с такой дальностью. */
    public static float dropDistance(float cargoRange){
        return Math.max(dropMin, Math.min(dropMax, cargoRange + dropMargin));
    }

    /** Что ждёт носителя на дороге до места высадки. */
    public static final class Forecast{
        /** Ожидаемый урон от турелей. */
        public float damage;
        /** Через сколько крупных клеток начинается огонь; -1 - не начинается. */
        public int dangerIn = -1;
    }

    /**
     * Идёт по воздушной дороге от клетки до круга высадки вокруг цели и складывает урон: турели бьют
     * всё время, пока носитель летит над клеткой.
     *
     * @param dps   урон в секунду по авиации по крупным клеткам
     * @param speed скорость носителя, мировых единиц за тик
     */
    public static void forecast(RouteField air, float[] dps, int cell, float speed,
                                float goalX, float goalY, float dropDistance, Forecast out){
        out.damage = 0f;
        out.dangerIn = -1;
        if(!(speed > 0f)) return;
        int width = air.width;
        for(int i = 0; i < maxSteps; i++){
            int x = cell % width, y = cell / width;
            float dx = IntelGrid.center(x) - goalX, dy = IntelGrid.center(y) - goalY;
            if(dx * dx + dy * dy <= dropDistance * dropDistance) return;
            int next = air.next(x, y);
            if(next < 0 || next == cell) return;
            float step = next % width != x && next / width != y ? diagonal : 1f;
            cell = next;
            if(!(dps[cell] > 0f)) continue;
            out.damage += dps[cell] * IntelGrid.cellSize * step / speed / 60f;
            if(out.dangerIn < 0) out.dangerIn = i;
        }
    }

    /** Пора ли высаживать, не долетев: огонь уже рядом, а пролететь его носителю не суждено. */
    public static boolean doomed(Forecast forecast, float health){
        return forecast.dangerIn >= 0 && forecast.dangerIn < doomSoonCells && forecast.damage >= health * doomShare;
    }

    /**
     * Годится ли клетка для высадки по наземной дороге пассажира: с неё должно быть куда идти, и не
     * через глубокую воду - иначе он так и встал бы на берегу.
     *
     * @return false - отсюда до цели пешком не дойти
     */
    public static boolean roadFrom(RouteField land, int tileX, int tileY){
        int width = land.width;
        int node = tileX + tileY * width;
        if(land.dist[node] == FieldSolver.unreachable) return false;
        for(int i = 0; i < maxSteps; i++){
            int next = land.next(node % width, node / width);
            if(next < 0 || next == node) return true;
            if(land.dist[node] - land.dist[next] >= deepStep) return false;
            node = next;
        }
        return true;
    }
}
