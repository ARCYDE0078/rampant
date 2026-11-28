package rampant.logic;

import rampant.squad.*;

/**
 * Налёты (диверсии): что стоит громить отдельным отрядом, кому идти и сколько это длится. Чистая Java.
 * <p>
 * У каждой постройки противника есть вес. Веса соседей складываются, и самое весомое скопление,
 * до которого не слишком опасно и не слишком далеко добираться, становится целью налёта.
 */
public final class RaidRules{
    /** Столько турель должна быть не в состоянии стрелять, чтобы считаться опустевшей: заминка подвоза не в счёт. */
    public static final float emptyTicks = 300f;

    /** Дыра в обороне: турель без патронов или без питания. */
    public static final float emptyTurret = 10f;
    /** Генератор в сети, питающей турели, весит от стольких до стольких - по тому, сколько даёт. */
    public static final float generatorMin = 1f, generatorMax = 10f;
    /** Генератор в посторонней сети интересен куда меньше; стоящий без топлива - тоже. */
    public static final float otherGrid = 0.4f, idleGenerator = 0.3f;
    /** Узлы и батареи ценны только в сети, питающей оборону. Узел - с таким числом связей. */
    public static final float node = 4f, battery = 3f;
    public static final int nodeLinks = 3;
    /**
     * Узел, от которого работает поддержка обороны: ремонт, ускорение, щиты. Уже первый такой блок делает
     * узел самостоятельной целью, каждый следующий добавляет немного.
     */
    public static final float supportFirst = 10f, supportMore = 3f, supportMax = 19f;
    /** Подвоз боеприпасов: бур, добывающий то, чем стреляют турели, и завод, который это делает. */
    public static final float ammoDrill = 4f, ammoFactory = 8f;
    /** «Шум» работающего производства. Он добавляется к весу и не зависит от обороны. */
    public static final float drillNoise = 2f, factoryNoise = 3f, unitNoise = 4f;
    /** Шум сглажен: за столько тиков вклад старого забывается наполовину. */
    public static final float noiseHalfLife = 30f * 60f;

    /** Скопление легче этого отдельного отряда не стоит: один бур налёта не вызывает. */
    public static final float minValue = 10f;
    /** Огромная ферма буров не должна перевешивать всё остальное: вес растёт всё медленнее и упирается сюда. */
    public static final float valueCap = 40f;
    /** Меньшая оценка (с поправками на огонь, потери и даль) - налёт не окупится. */
    public static final float minScore = 4f;
    /** Насколько самый плотный огонь у цели обесценивает её. */
    public static final float threatWeight = 0.75f;
    /** Столько памяти о потерях у цели обесценивает её вдвое. */
    public static final float deathsRef = 20f;
    /** Цель на таком удалении ценится вдвое меньше ближней. Мировые единицы. */
    public static final float distanceRef = 1200f;
    /** Кроме самого окна в налёт берут и то, что не дальше этого от середины тяжести: сосед за краем не должен уцелеть. */
    public static final float targetRadius = 68f;
    public static final int maxTargets = 24;
    /** Неудача отвергает и середины на столько клеток вокруг: их окна накрывают те же постройки. */
    public static final int shunCells = 2;

    /** Меньшим числом в налёт не ходят. */
    public static final int minRaiders = 3;
    /** Отряд не больше этого уходит целиком, от большего отделяется треть, но не больше стольких же. */
    public static final int maxWhole = 8, maxRaiders = 8;
    /** Столько отряду дают собраться после появления: дольше, чем клещам, - им отряд достаётся первым. */
    public static final float formTicks = 240f;
    /** Сколько ждать расчёта дороги, пауза после налёта, после неудачной попытки и до возврата к негодной цели. */
    public static final float planTicks = 300f, cooldownTicks = 2700f, retryTicks = 600f, rejectTicks = 3600f;
    /** Налёт длится по расстоянию, но не меньше и не больше этого. */
    public static final float minActiveTicks = 3600f, maxActiveTicks = 10800f;
    private static final float spareTicks = 1200f, delayFactor = 2f;
    /** Во сколько раз дорога к цели может быть дороже (или дальше) дороги к ядру, и запас для коротких дорог. */
    public static final float maxDetour = 2.5f;
    public static final int detourSlack = 640;
    public static final float flightSlack = 800f;
    /** Налётчик останавливается, когда до цели остаётся такая доля его дальности. */
    public static final float aimShare = 0.9f;

    private RaidRules(){}

    /**
     * Вес генератора. Берётся корень из выработки: реактор важнее солнечной панели, но поле из полусотни
     * панелей не должно затмить всё остальное.
     */
    public static float generator(float powerPerSecond, boolean feedsDefense, boolean working){
        float value = (float)Math.sqrt(Math.max(0f, powerPerSecond)) / 3f;
        value = Math.max(generatorMin, Math.min(generatorMax, value));
        if(!feedsDefense) value *= otherGrid;
        return working ? value : value * idleGenerator;
    }

    /**
     * Вес силового узла; 0 - не цель.
     *
     * @param defense узел с несколькими связями в сети, питающей турели
     * @param support сколько работающих блоков поддержки подключено прямо к нему
     */
    public static float powerNode(boolean defense, int support){
        float value = defense ? node : 0f;
        if(support > 0) value += Math.min(supportMax, supportFirst + (support - 1) * supportMore);
        return value;
    }

    /** Сглаженная доля времени, что постройка работает: от 0 до 1. */
    public static float activity(float old, boolean working, float ticks){
        float keep = (float)Math.pow(0.5, ticks / noiseHalfLife);
        return old * keep + (working ? 1f : 0f) * (1f - keep);
    }

    /** Вес скопления с учётом насыщения: малые суммы почти не меняются, большие упираются в {@link #valueCap}. */
    public static float soft(float value){
        return value <= 0f ? 0f : valueCap * (float)(1.0 - Math.exp(-value / valueCap));
    }

    /**
     * Насколько заманчив налёт на скопление.
     *
     * @param fire доля от самого плотного огня у цели, 0..1
     * @param deaths память о недавних потерях вокруг неё
     * @param distance сколько до неё от отряда
     * @return 0, если скопление слишком мелкое
     */
    public static float score(float value, float fire, float deaths, float distance){
        if(value < minValue) return 0f;
        return soft(value) * (1f - threatWeight * Math.max(0f, Math.min(1f, fire)))
            / (1f + Math.max(0f, deaths) / deathsRef) / (1f + Math.max(0f, distance) / distanceRef);
    }

    /**
     * Сколько юнитов уходит в налёт.
     *
     * @param size всех в отряде
     * @param eligible из них бойцов, без саппортов и отставших
     * @return 0 - некому; eligible - идёт весь отряд; меньше - столько бойцов отделяется
     */
    public static int raiders(int size, int eligible){
        if(eligible < minRaiders) return 0;
        if(size <= maxWhole) return eligible;
        int part = Math.max(minRaiders, Math.min(maxRaiders, Math.round(eligible / 3f)));
        //оставшимся должно хватать на отряд, иначе незачем и делить
        return eligible - part < SquadRules.minToRally ? eligible : part;
    }

    /** Не уходит ли отряд на край света ради этой цели: сравнение цен двух дорог по земле. */
    public static boolean worthWalking(long toCore, long toTarget){
        return toTarget <= (long)(toCore * maxDetour) + detourSlack;
    }

    /** То же по воздуху, по прямым расстояниям. */
    public static boolean worthFlying(float toCore, float toTarget){
        return toTarget <= toCore * maxDetour + flightSlack;
    }

    /**
     * Сколько тиков отводится на налёт.
     *
     * @param distance длина дороги в мировых единицах
     * @param speed скорость самого медленного, мировых единиц за тик
     */
    public static float activeTicks(float distance, float speed){
        float travel = speed > 0.01f ? distance / speed : maxActiveTicks;
        return Math.max(minActiveTicks, Math.min(maxActiveTicks, spareTicks + travel * delayFactor));
    }
}
