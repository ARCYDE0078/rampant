package rampant.logic;

/**
 * Правила уклонения от артиллерии. Чистая Java без движка.
 * Расстояния - в мировых единицах (8 - одна клетка), время - в тиках.
 */
public final class DodgeRules{
    /** Раньше стольких тиков после выстрела снаряд не замечают: реакция не мгновенная. */
    public static final float reaction = 12f;
    /** Запас за краем взрыва, чтобы не стоять точно на его границе. */
    private static final float clearance = 3f;
    /** Разгоняется и поворачивает юнит не мгновенно: на всё расстояние «скорость × время» рассчитывать нельзя. */
    private static final float agility = 0.85f;
    private static final float slack = 3f;
    /** Сколько стоит лишняя дорога внутри взрыва по сравнению с продвижением к цели. */
    private static final float exposure = 0.25f;

    /** Столько тиков пути юнит согласен потерять на уклонения, прежде чем пойти напролом. */
    public static final float patience = 240f;
    /** Сколько потерянного возвращает тик спокойной ходьбы: пережидая непрерывный огонь, теряют не больше половины пути. */
    private static final float recovery = 1f;

    private DodgeRules(){}

    /**
     * Потерянный путь после очередного тика уклонения. forward - доля скорости вдоль своей дороги:
     * 1 - идёт как шёл и ничего не теряет, 0 - стоит, -1 - пятится и теряет вдвое больше.
     */
    public static float spend(float spent, float delta, float forward){
        return Math.min(patience, spent + delta * Math.max(0f, Math.min(2f, 1f - forward)));
    }

    public static float rest(float spent, float delta){
        return Math.max(0f, spent - delta * recovery);
    }

    /** Во сколько раз путь снаряда за ticks тиков длиннее нынешней скорости (с учётом торможения drag). */
    public static float travel(float ticks, float drag){
        if(!(ticks > 0f)) return 0f;
        if(!(drag > 0.00001f)) return ticks;
        return (float)((1.0 - Math.pow(1.0 - drag, ticks)) / drag);
    }

    /** Ближе этого к месту падения юнит такой толщины получит урон. */
    public static float danger(float splashRadius, float hitSize){
        return splashRadius + hitSize / 2f + clearance;
    }

    /** Сколько юнит успеет пройти до взрыва. */
    public static float reach(float speed, float ticks){
        return Math.max(0f, speed * ticks * agility) + slack;
    }

    /** Накроет ли взрыв радиусом radius точку (px, py) относительно его центра. */
    public static boolean hits(float px, float py, float radius){
        return px * px + py * py < radius * radius;
    }

    /**
     * Сколько идти из точки (px, py) относительно места взрыва в сторону (dx, dy) единичной длины,
     * чтобы выйти за radius. 0 - уже снаружи.
     */
    public static float exit(float px, float py, float dx, float dy, float radius){
        float outside = px * px + py * py - radius * radius;
        if(outside >= 0f) return 0f;
        float along = px * dx + py * dy;
        return -along + (float)Math.sqrt(along * along - outside);
    }

    /**
     * Насколько хорош безопасный вариант: forward - сколько юнит успеет пройти по своему пути
     * (назад - отрицательное), exit - сколько ему идти до края взрыва. Больше - лучше.
     * Стоящему на месте идти некуда: у него выигрывает кратчайший выход.
     */
    public static float score(float forward, float exit){
        return forward - exit * exposure;
    }
}
