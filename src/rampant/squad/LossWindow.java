package rampant.squad;

import java.util.Arrays;

/** Потери за последние секунды: кольцо из коротких отрезков времени. Чистая Java. */
public final class LossWindow{
    private static final int slots = 12;
    private static final float slotTicks = 30f;
    /** За сколько тиков помнятся потери. */
    public static final float ticks = slots * slotTicks;

    private final float[] sums = new float[slots];
    /** Номер отрезка времени, который сейчас лежит в ячейке. */
    private final int[] stamps = new int[slots];

    public LossWindow(){
        clear();
    }

    public void add(float now, float amount){
        if(!(amount > 0f)) return;
        int stamp = stamp(now), i = stamp % slots;
        if(stamps[i] != stamp){
            stamps[i] = stamp;
            sums[i] = 0f;
        }
        sums[i] += amount;
    }

    public float sum(float now){
        int oldest = stamp(now) - slots;
        float total = 0f;
        for(int i = 0; i < slots; i++){
            if(stamps[i] > oldest) total += sums[i];
        }
        return total;
    }

    /** Переносит сюда потери другого окна - при объединении отрядов. */
    public void addAll(LossWindow other){
        for(int i = 0; i < slots; i++){
            if(other.stamps[i] < 0) continue;
            if(stamps[i] == other.stamps[i]) sums[i] += other.sums[i];
            else if(stamps[i] < other.stamps[i]){
                stamps[i] = other.stamps[i];
                sums[i] = other.sums[i];
            }
        }
    }

    public void clear(){
        Arrays.fill(sums, 0f);
        Arrays.fill(stamps, -1);
    }

    private static int stamp(float now){
        return (int)(now / slotTicks);
    }
}
