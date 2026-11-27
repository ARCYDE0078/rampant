package rampant.logic;

/**
 * Антизастревание. Юнит, который должен идти, но большую часть последних секунд топчется на месте,
 * на время отдаётся обычному ИИ игры: у того свои приёмы, а наши хитрости в тесноте могут мешать.
 * Чистая Java.
 */
public final class StuckWatch{
    public static final float sampleTicks = 60f;
    /** Сколько из последних замеров должны попасть в одно место. */
    public static final int samples = 10, needed = 7;
    /** Что считать «тем же местом» (мировые единицы, полтора тайла). */
    public static final float radius = 12f;
    public static final float fallbackTicks = 60f * 30f;

    private final float[] xs = new float[samples], ys = new float[samples];
    private int count, head;
    private float timer, fallback;

    /** @param moving шёл ли юнит по нашей воле; если стоял нарочно, прежние замеры ничего не значат */
    public void update(float delta, float x, float y, boolean moving){
        if(fallback > 0f){
            fallback -= delta;
            return;
        }
        if(!moving){
            forget();
            return;
        }
        timer += delta;
        if(timer < sampleTicks) return;
        timer = 0f;

        xs[head] = x;
        ys[head] = y;
        head = (head + 1) % samples;
        if(count < samples) count++;

        int near = 0;
        for(int i = 0; i < count; i++){
            float dx = xs[i] - x, dy = ys[i] - y;
            if(dx * dx + dy * dy <= radius * radius) near++;
        }
        if(near >= needed){
            forget();
            fallback = fallbackTicks;
        }
    }

    private void forget(){
        count = head = 0;
        timer = 0f;
    }

    /** Действует ли сейчас обычный ИИ вместо нашего. */
    public boolean fallingBack(){
        return fallback > 0f;
    }
}
