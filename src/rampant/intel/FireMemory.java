package rampant.intel;

import java.util.*;

/**
 * Что ИИ помнит об огне турелей, когда прокладывает дороги: о каждой отдельно. Новый и усилившийся огонь
 * учитывается сразу, а ослабевший или пропавший тает постепенно. Так турель, у которой на секунду
 * кончились патроны, не открывает врагу «безопасный» проход, и юниты не мечутся. Живёт в игровом потоке.
 * Чистая Java.
 */
public final class FireMemory{
    private static final class Entry{
        float x, y, range, minRange, dps;
    }

    //порядок вставки сохраняется: одинаковая память даёт одинаковые снимки
    private final LinkedHashMap<Integer, Entry> entries = new LinkedHashMap<>();
    private FireDiscs snapshot;
    private float snapshotMargin;

    /** Перед новым обходом: всё прежнее слабеет в keep раз. Совсем слабое забывается. */
    public void fade(float keep){
        for(Iterator<Entry> it = entries.values().iterator(); it.hasNext(); ){
            Entry entry = it.next();
            entry.dps *= keep;
            if(entry.dps < 1f) it.remove();
        }
        snapshot = null;
    }

    /** Что турель выдаёт прямо сейчас. Ничего не выдающая о себе не напоминает. */
    public void report(int key, float x, float y, float range, float minRange, float dps){
        if(!(dps > 0f)) return;
        Entry entry = entries.get(key);
        if(entry == null) entries.put(key, entry = new Entry());
        entry.x = x;
        entry.y = y;
        entry.range = range;
        entry.minRange = minRange;
        entry.dps = Math.max(entry.dps, dps);
        snapshot = null;
    }

    /** Забыть прошлое этой турели: остаётся только нынешнее. */
    public void settle(int key, float current){
        Entry entry = entries.get(key);
        if(entry == null) return;
        if(current > 0f){
            entry.dps = current;
        }else{
            entries.remove(key);
        }
        snapshot = null;
    }

    /**
     * Снимок для прокладки дорог. Пока память не менялась, возвращается тот же самый объект.
     *
     * @param margin запас к дальности: юнит, задевающий круг краем, уже под огнём
     */
    public FireDiscs discs(float margin){
        if(snapshot != null && snapshotMargin == margin) return snapshot;
        float[] data = new float[entries.size() * FireDiscs.stride];
        int i = 0;
        for(Entry entry : entries.values()){
            data[i++] = entry.x;
            data[i++] = entry.y;
            data[i++] = entry.range + margin;
            data[i++] = Math.max(0f, entry.minRange - margin);
            data[i++] = entry.dps;
        }
        snapshotMargin = margin;
        return snapshot = new FireDiscs(data, entries.size());
    }
}
