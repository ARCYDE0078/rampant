package rampant.logic;

/**
 * Подскок: умеющий взлетать на миг отрывается от земли, когда в него вот-вот прилетит оттуда, где по
 * воздуху не бьют. Чистая Java без движка; расстояния - в мировых единицах, время - в тиках.
 */
public final class HopRules{
    /** За столько тиков до удара пора взлетать: даже самый тяжёлый успевает оторваться как следует. */
    public static final float lead = 14f;
    /** И столько после него ещё держаться в воздухе. */
    public static final float after = 6f;
    /** Заряд не короче этого виден заранее. От выстрела без заряда подскоком не уйти. */
    public static final float minCharge = 12f;
    /** Столько тиков в воздухе из-за подскоков юнит согласен провести, прежде чем остаться на земле. */
    public static final float patience = 240f;
    /** Сколько из этого возвращает тик на земле: под непрерывным огнём в воздухе проводят не больше половины. */
    private static final float recovery = 1f;
    /** Запас по бокам луча. */
    private static final float beamSlack = 4f;

    private HopRules(){}

    /** Пора ли взлетать от удара, до которого left тиков. */
    public static boolean due(float left){
        return left > 0f && left <= lead;
    }

    /** Сколько осталось до выстрела: charge - доля набранного заряда, delay - весь заряд в тиках. */
    public static float chargeLeft(float charge, float delay){
        return Math.max(1f, (1f - charge) * delay);
    }

    /** Сколько летит снаряд до цели; без скорости (луч, молния) он там сразу. */
    public static float flight(float distance, float speed){
        return speed > 0.01f ? distance / speed : 0f;
    }

    /**
     * Накроет ли прямой выстрел юнита толщиной hitSize, стоящего в (dx, dy) от турели.
     *
     * @param rotation куда смотрит турель, в градусах
     * @param length насколько далеко достаёт выстрел от её середины
     */
    public static boolean onBeam(float dx, float dy, float rotation, float length, float hitSize){
        double angle = Math.toRadians(rotation);
        float cos = (float)Math.cos(angle), sin = (float)Math.sin(angle);
        float along = dx * cos + dy * sin;
        float reach = hitSize / 2f + beamSlack;
        return along >= 0f && along <= length + reach && Math.abs(dx * sin - dy * cos) <= reach;
    }

    /** Накопленное в воздухе после очередного тика: прыжок добавляет, земля возвращает. */
    public static float spend(float spent, float delta, boolean rising){
        return rising ? Math.min(patience, spent + delta) : Math.max(0f, spent - delta * recovery);
    }
}
