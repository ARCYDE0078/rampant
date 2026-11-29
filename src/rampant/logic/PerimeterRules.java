package rampant.logic;

/**
 * Осада по периметру. Летун, бьющий по земле дальше большинства зениток, не лезет под них вместе со
 * всеми: встаёт на краю там, где они его не достают, а такие же соседи расходятся по кольцу. Часть
 * воздушных второго и третьего уровня держится при них и прикрывает.
 */
public final class PerimeterRules{
    /** С такой дальности по земле летуну есть откуда бить турели из-за их радиуса. */
    public static final float standoffReach = 300f;
    /** Какая доля воздушных второго и третьего уровня держится при осаждающих. */
    public static final float escortShare = 0.3f;
    public static final int escortMinTier = 2, escortMaxTier = 3;
    /** Дальше этого от опекаемого эскорт за противником не гонится. */
    public static final float leash = 200f;
    /** Просвет между эскортом и тем, кого он прикрывает. */
    private static final float escortGap = 32f;
    /** Ближе этого друг к другу осаждающие не встают... */
    public static final float minSpacing = 96f;
    /** ...а крупные держатся ещё шире: на столько своих размеров. */
    private static final float spacingHits = 2.2f;
    /** Как близко к дальнему краю вставать у турели, которая по воздуху не бьёт. */
    private static final float harmlessShare = 0.85f;
    /** Шаг, с которым пробуются места на кольце, и сколько их всего. */
    private static final float step = 15f;
    public static final int angles = 24;
    /** Эскорт расходится вокруг опекаемого, начиная с дальней от турели стороны. */
    private static final float[] flanks = {0f, 60f, -60f, 120f, -120f, 30f, -30f, 90f, -90f};

    private PerimeterRules(){}

    public static boolean standoff(float groundReach){
        return groundReach >= standoffReach;
    }

    public static boolean escortTier(int tier){
        return tier >= escortMinTier && tier <= escortMaxTier;
    }

    /** Сколько из подходящих летунов идёт в эскорт: примерно треть, но хотя бы один. */
    public static int escorts(int eligible){
        return eligible <= 0 ? 0 : Math.max(1, Math.round(eligible * escortShare));
    }

    public static float spacing(float hitSize, float otherHitSize){
        return Math.max(minSpacing, (hitSize + otherHitSize) / 2f * spacingHits);
    }

    /** i-й угол в порядке удаления от своей стороны кольца: 0, 15, -15, 30, ... 180. */
    public static float offset(int i){
        int ring = (i + 1) / 2;
        return (i % 2 == 1 ? ring : -ring) * step;
    }

    /** Где вставать у турели, которой по воздуху не достать: у дальнего края, с запасом на снос. */
    public static float harmlessStand(float reach, float buildSize){
        return KiteRules.outer(reach, buildSize) * harmlessShare;
    }

    /** Сколько мест в одном круге эскорта. */
    public static int flankCount(){
        return flanks.length;
    }

    /** На сколько градусов от направления «прочь от турели» держится эскорт с этим номером. */
    public static float flank(int slot){
        return flanks[slot % flanks.length];
    }

    /** На каком расстоянии от опекаемого; когда стороны кончились, начинается следующий круг. */
    public static float escortDistance(float wardSize, float hitSize, int slot){
        return (wardSize + hitSize) / 2f + escortGap + (slot / flanks.length) * (hitSize + escortGap);
    }
}
