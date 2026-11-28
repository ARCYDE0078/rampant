package rampant.logic;

/**
 * Удар земли и воздуха разом: кто кого ждёт и кому пора. «Вторая половина» для отряда - свои отряды
 * другого способа передвижения неподалёку. Чистая Java.
 */
public final class CombinedRules{
    /** Не дальше этого от точки сбора (мировые единицы, 80 клеток). */
    public static final float reach = 640f;
    /** Турели заняты отрядом, когда под их огнём хотя бы столько его участников... */
    public static final int engagedMembers = 2;
    /** ...и это было не раньше чем столько тиков назад. */
    public static final float fresh = 60f * 2f;
    /** Дольше этого вторую половину не ждут. */
    public static final float patience = 60f * 30f;
    /** Пока турели заняты другими, для удара достаточно этой доли отряда. */
    public static final float share = 0.5f;

    /** Чем занят отряд второй половины. Отступающие не в счёт. */
    public enum Stage{
        /** Идёт по своей дороге. */
        marching,
        /** Копится, и подошли ещё не все, кто нужен. */
        gathering,
        /** Собрался и ждёт только своего часа. */
        gathered,
        /** Ударил. */
        striking,
        /** Идёт до конца. */
        doomed
    }

    private CombinedRules(){}

    /** Заняты ли им турели. Копящиеся стоят в стороне от огня и никого не отвлекают. */
    public static boolean busying(Stage stage, float sinceFire){
        return stage != Stage.gathering && stage != Stage.gathered && sinceFire <= fresh;
    }

    /**
     * Стоит ли собранному отряду подождать такую вторую половину, пока турели ею не заняты.
     * Ведут наземные: авиация ждёт, пока те не окажутся под огнём, а наземные ждут авиацию, лишь пока она
     * ещё в пути или собирается. Поэтому обе половины не замирают друг перед другом.
     */
    public static boolean worthWaiting(boolean flying, Stage partner){
        if(flying) return partner != Stage.doomed;
        return partner == Stage.marching || partner == Stage.gathering;
    }
}
