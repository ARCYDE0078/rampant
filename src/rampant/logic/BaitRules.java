package rampant.logic;

/**
 * Правила приманок. Перед турелью с редким, но тяжёлым залпом крепкий юнит ждёт у края её дальности,
 * пока дешёвые идут вперёд: залп достаётся им, а крепкий заходит, пока турель перезаряжается.
 * Чистая Java без движка. Расстояния - в мировых единицах (8 - одна клетка), время - в тиках.
 */
public final class BaitRules{
    /** Залп слабее этого пережидать незачем. Порог выше залпа ряби: он раскидан по площади и часто повторяется. */
    public static final float minVolley = 600f;
    /** Перезарядка короче этой окна не даёт: пока дойдёшь, турель уже снова готова. */
    public static final float minReload = 90f;
    /** У турелей дальше этого стоять бессмысленно: за одну перезарядку до них всё равно не дойти. */
    public static final float maxRange = 640f;
    /** Приманка должна быть во столько раз дешевле (по здоровью) того, кто ждёт. */
    public static final float cheapRatio = 3f;
    /** Меньше стольких дешёвых залп на себя не оттянут. */
    public static final int minBaits = 3;
    /** Дешёвый считается идущим на турель, если он не дальше её досягаемости плюс это. */
    public static final float drawMargin = 160f;
    /** Ждут в этой полосе перед краем досягаемости. Кто ближе edgeGap - тот уже зашёл. */
    public static final float edgeGap = 6f, holdZone = 28f;
    /** Сколько клеток дороги вперёд смотреть: заведёт ли она под эту турель. */
    public static final int lookAhead = 6;
    /** Окно открыто, пока набрано меньше этой доли перезарядки. */
    public static final float openShare = 0.5f;
    /** Ради залпа слабее этой доли своего здоровья не ждут. */
    public static final float worthShare = 0.1f;
    /** Дольше этого в сумме не ждут: приманки, видно, пошли не туда. */
    public static final float maxWait = 600f;
    /** Спустя столько без ожидания терпение восстанавливается. */
    public static final float restTicks = 20f * 60f;

    private BaitRules(){}

    /** Из-за такой ли турели вообще стоит заводить приманки. */
    public static boolean heavy(float volley, float reload, float range){
        return volley >= minVolley && reload >= minReload && range <= maxRange;
    }

    /** Годится ли юнит с таким здоровьем в приманки тому, у кого здоровье health. */
    public static boolean cheap(float baitHealth, float health){
        return baitHealth * cheapRatio <= health;
    }

    /** Страшен ли залп настолько, чтобы ради него стоять: гиганту царапина того не стоит. */
    public static boolean worth(float volley, float health){
        return volley >= health * worthShare;
    }

    /** Готова ли турель (или будет готова скоро). Простаивающая держит полный счётчик, после выстрела он падает. */
    public static boolean loaded(float counter, float reload){
        return counter >= reload * openShare;
    }

    /** Стоит ли юнит там, где ждут: у самого края, но ещё снаружи. */
    public static boolean waitingSpot(float distance, float reach){
        return distance > reach + edgeGap && distance <= reach + holdZone;
    }

    /**
     * Держит самые маленькие здоровья по возрастанию. Последняя ячейка после этого отвечает на вопрос
     * «наберётся ли приманок»: если она дешева для кого-то, то дешевы и все перед ней.
     */
    public static void keepSmallest(float[] smallest, float health){
        for(int i = 0; i < smallest.length; i++){
            if(health < smallest[i]){
                for(int j = smallest.length - 1; j > i; j--) smallest[j] = smallest[j - 1];
                smallest[i] = health;
                return;
            }
        }
    }

    /** Сколько терпения уже израсходовано, если в прошлый раз ждали sinceLast тиков назад. */
    public static float spent(float waited, float sinceLast){
        return sinceLast >= restTicks ? 0f : waited;
    }
}
