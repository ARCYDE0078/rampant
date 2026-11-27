package rampant.logic;

/**
 * Правила рассредоточения под взрывами и строя. Чистая Java без движка.
 * Все расстояния - в мировых единицах (8 - одна клетка).
 */
public final class SpreadRules{
    /** Взрывы мельче этого соседей и так не задевают: из-за них не расходятся. */
    public static final float minSplash = 10f;
    /** Шире этого строй не растягивают: от самых больших взрывов всё равно не уйти, а отряд бы рассыпался. */
    public static final float maxSpacing = 56f;
    /** Расходиться начинают заранее, за столько до края досягаемости турели. */
    public static final float approach = 40f;
    /** Насколько сильно отворот от соседей может перебить движение по дороге (доля скорости). */
    private static final float strength = 0.9f;
    /** Как бы ни теснили, вперёд по дороге юнит идёт хотя бы с этой долей скорости. */
    public static final float minForward = 0.35f;

    /** Щитом считается тот, чьё оружие бьёт хотя бы настолько ближе: ему всё равно идти вперёд. */
    public static final float rangeGap = 40f;
    /** Прятаться стоит, если у щитов вместе хотя бы такая доля здоровья прячущегося. */
    private static final float shieldShare = 0.8f;
    /** Щиты дальше этого не ждут: они заняты своим, и стоять ради них незачем. */
    public static final float formationReach = 200f;
    /** С какой скоростью идёт задний ряд, пока впереди никого. Не стоит: в узком проходе он запер бы своих. */
    public static final float slowPace = 0.25f;

    private SpreadRules(){}

    /** На каком расстоянии от соседа такой толщины один взрыв не накроет обоих; 0 - расходиться не из-за чего. */
    public static float spacing(float splash, float neighbourSize){
        if(!(splash >= minSplash)) return 0f;
        return Math.min(maxSpacing, splash + neighbourSize / 2f);
    }

    /** Насколько сильно отворачивать от соседа: вплотную - 1, на нужном расстоянии - 0. */
    public static float weight(float distance, float spacing){
        return distance < spacing ? 1f - distance / spacing : 0f;
    }

    /**
     * Подправляет скорость (mx, my) отворотом (px, py) - суммой единичных направлений от соседей с их весами.
     * Скорость не растёт, а доля вперёд не опускается ниже {@link #minForward}. Результат кладётся в out.
     */
    public static void steer(float mx, float my, float px, float py, float[] out){
        out[0] = mx;
        out[1] = my;
        float speed = (float)Math.sqrt(mx * mx + my * my);
        float push = (float)Math.sqrt(px * px + py * py);
        if(!(speed > 0.0001f) || !(push > 0.0001f)) return;

        float scale = strength * speed / Math.max(1f, push);
        float x = mx + px * scale, y = my + py * scale;
        float fx = mx / speed, fy = my / speed;
        float forward = x * fx + y * fy;
        if(forward < speed * minForward){
            float add = speed * minForward - forward;
            x += fx * add;
            y += fy * add;
        }
        float length = (float)Math.sqrt(x * x + y * y);
        if(length > speed){
            x *= speed / length;
            y *= speed / length;
        }
        out[0] = x;
        out[1] = y;
    }

    /** Годится ли юнит с такой дальностью в щиты тому, у кого дальность myRange. */
    public static boolean shields(float range, float myRange){
        return range + rangeGap <= myRange;
    }

    /** Место ли этому юниту в заднем ряду: щитов в отряде набирается достаточно. */
    public static boolean rearguard(float shieldHealth, float health){
        return shieldHealth > 0f && shieldHealth >= health * shieldShare;
    }
}
