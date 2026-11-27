package rampant.logic;

/** Клещи: когда делить отряд и годится ли найденный обход. Чистая Java. */
public final class PincerRules{
    /** Меньше такой оравы делить нечего: основным силам было бы не из кого бить. */
    public static final int minSize = 6;
    public static final float decoyShare = 0.25f;
    public static final int decoyMin = 2, decoyMax = 6;
    /** Столько отряду дают собраться после появления: волна выходит не вся в один тик. */
    public static final float formTicks = 180f;
    /** Сколько ждать расчёта обхода, сколько клещи длятся самое долгое и пауза до следующих у той же команды. */
    public static final float planTicks = 300f, activeTicks = 7200f, cooldownTicks = 5400f, retryTicks = 600f;
    /** Дорога до цели короче стольких клеток - заходить сбоку уже поздно. */
    public static final int minPath = 40;
    /** Полоса вдоль главной дороги, в крупных клетках в каждую сторону: ближе неё - это не «другая сторона». */
    public static final int bandRadius = 3;
    /** Добавка за клетку полосы в единицах ThreatCost.scale - как четыре лишние свободные клетки. */
    public static final int bandPenalty = 32;
    /** Начало и конец дороги общие у обеих: старт полосой не накрывается, а обе цифры не идут в сравнение. */
    public static final int startSkip = 16, goalSkip = 16;
    /** Обход, который большую часть пути жмётся к главной дороге, - не обход. */
    public static final float maxShared = 0.4f;
    /** Во сколько раз обход может быть дороже главной дороги, и небольшой запас сверху для коротких дорог. */
    public static final float maxCostRatio = 1.8f;
    public static final int costSlack = 320;
    /** Приманка шумела не раньше этого - основным силам пора бить. */
    public static final float noiseTicks = 600f;
    /** Ближе этого к ядру обход пройден: дальше обычная дорога. Мировые единицы. */
    public static final float arriveDistance = 200f;

    private PincerRules(){}

    /** Сколько юнитов уходит шуметь. */
    public static int decoySize(int eligible){
        return Math.max(decoyMin, Math.min(decoyMax, Math.round(eligible * decoyShare)));
    }

    /**
     * Добавочная цена по крупным клеткам вокруг главной дороги. Конец дороги накрывается тоже:
     * так обход вынужден подходить к цели с другой стороны.
     *
     * @param path клетки дороги по порядку, номера в сетке шириной fieldWidth
     */
    public static int[] band(int[] path, int count, int fieldWidth, int coarseWidth, int coarseHeight, int cell){
        int[] band = new int[coarseWidth * coarseHeight];
        for(int i = startSkip; i < count; i++){
            int cx = path[i] % fieldWidth / cell, cy = path[i] / fieldWidth / cell;
            for(int y = Math.max(0, cy - bandRadius); y <= Math.min(coarseHeight - 1, cy + bandRadius); y++){
                for(int x = Math.max(0, cx - bandRadius); x <= Math.min(coarseWidth - 1, cx + bandRadius); x++){
                    band[x + y * coarseWidth] = bandPenalty;
                }
            }
        }
        return band;
    }

    /** Какая доля середины обхода идёт по полосе. Дорога без середины считается идущей по ней целиком. */
    public static float shared(int[] path, int count, int fieldWidth, int[] band, int coarseWidth, int cell){
        int inside = 0, total = 0;
        for(int i = startSkip; i < count - goalSkip; i++){
            total++;
            if(band[path[i] % fieldWidth / cell + path[i] / fieldWidth / cell * coarseWidth] > 0) inside++;
        }
        return total == 0 ? 1f : (float)inside / total;
    }

    /** Стоит ли идти в обход: он действительно стороной и не намного хуже прямого. */
    public static boolean viable(long mainCost, long flankCost, float shared){
        return shared <= maxShared && flankCost <= (long)(mainCost * maxCostRatio) + costSlack;
    }

    /** Приманка уже в бою, а у основных сил на месте хотя бы половина - ждать остальных незачем. */
    public static boolean strikeNow(boolean noise, int eligible, int ready){
        return noise && ready > 0 && ready * 2 >= eligible;
    }
}
