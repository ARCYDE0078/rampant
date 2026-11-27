package rampant.logic;

import rampant.path.*;

/** Память о потерях в маршрутах: где недавно полегло много своих, дорога временно дороже. Чистая Java. */
public final class MemoryRules{
    /** Память слабее этой - случайность: одна-две мелкие потери дорогу не меняют. */
    public static final float threshold = 3f;
    /** При такой памяти сверх порога добавка доходит примерно до двух третей потолка. */
    public static final float ref = 12f;
    /** Потолки в тех же единицах, что у {@link ThreatCost}: вдвое ниже, чем у самих турелей. */
    public static final float groundMax = 10f, airMax = 6f;

    private MemoryRules(){}

    public static int penalty(float deaths, float max){
        float over = deaths - threshold;
        if(!(over > 0f)) return 0;
        return Math.round(max * ThreatCost.scale * (float)(1.0 - Math.exp(-over / ref)));
    }

    /**
     * @param penalty цена по крупным клеткам, память прибавляется к ней
     * @param deaths слой памяти о потерях той же сетки
     */
    public static void add(int[] penalty, float[] deaths, float max){
        for(int i = 0; i < penalty.length; i++) penalty[i] += penalty(deaths[i], max);
    }
}
