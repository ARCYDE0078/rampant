package rampant.logic;

/** Когда враг считает, что обороне не хватает энергии. Чистая Java. */
public final class PowerRules{
    /** Столько тиков нехватка должна держаться: короткая просадка от пары залпов не в счёт. */
    public static final float sustain = 60f * 5f;
    /** Перерывы короче этого счёт не сбивают. */
    public static final float blink = 60f;
    /** Меньшую долю всего, что сети обороны потребляют, не замечают. */
    public static final float noticeable = 0.05f;
    /** Столько тиков после нехватки враг ждёт, что она повторится... */
    public static final float memory = 60f * 60f * 3f;
    /** ...и ради этого готов задержать собранный отряд не дольше чем на столько. */
    public static final float patience = 60f * 45f;
    /** Пока энергии не хватает, для удара достаточно этой доли отряда. */
    public static final float share = 0.5f;

    private PowerRules(){}

    /**
     * @param shortfall сколько энергии не хватает сетям, где потребление выше производства
     * @param demand    сколько всего потребляют сети обороны
     */
    public static boolean lacking(float shortfall, float demand){
        return demand > 0f && shortfall > demand * noticeable;
    }

    /** Ведёт счёт времени для обороны, с которой воюет одна команда. */
    public static final class Meter{
        private float since = Float.NEGATIVE_INFINITY, lastLack = Float.NEGATIVE_INFINITY,
            lastLow = Float.NEGATIVE_INFINITY;

        public void note(boolean lacking, float now){
            if(!lacking) return;
            if(now - lastLack > blink) since = now;
            lastLack = now;
            if(now - since >= sustain) lastLow = now;
        }

        /** Энергии не хватает уже несколько секунд подряд и прямо сейчас. */
        public boolean low(float now){
            return now - lastLow <= blink;
        }

        /** Так было недавно. */
        public boolean recent(float now){
            return now - lastLow <= memory;
        }
    }
}
