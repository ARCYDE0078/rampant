package rampant.logic;

/**
 * Охота на юнит игрока: несколько быстрых летунов ловят его там, где его не прикрывают турели.
 * Чистая Java - проверяется отдельно от игры.
 */
public final class HuntRules{
    /** Меньшим числом гоняться незачем, а большим - враг оголял бы волну. */
    public static final int minHunters = 2, maxHunters = 4;
    /** Охотников берут не дальше этого от добычи (мировые единицы, 60 клеток). */
    public static final float searchRadius = 480f;
    /** Кто отстал дальше этого, погоню бросает. */
    public static final float loseRadius = 800f;
    /** Медленнее этого за игроком не угнаться (мировые единицы в тик). */
    public static final float minSpeed = 1.5f;
    /** Столько тиков юнит игрока должен пробыть без прикрытия: пролетающего мимо дыры не ловят. */
    public static final float exposure = 60f * 2f;
    /** Строящего ждать почти незачем: он занят и далеко не денется, а стройку важно сорвать. */
    public static final float builderExposure = 45f;
    /** Столько после последней стройки игрок ещё считается строящим: паузы между блоками не в счёт. */
    public static final float buildMemory = 60f * 3f;
    /** Столько тиков добыча под турелями - и охота окончена. */
    public static final float coverGrace = 60f;
    /** Столько тиков охотник сам под огнём - и он выходит из охоты. */
    public static final float burnGrace = 45f;
    public static final float duration = 60f * 25f;
    /** После охоты того же игрока столько не трогают. */
    public static final float cooldown = 60f * 60f;
    /** Дальше этого вперёд движение добычи не угадывают (тики). */
    public static final float maxLead = 90f;
    /** На сколько впереди добычи, в сторону её укрытия, перехватывают те, кто отрезает дорогу. */
    public static final float cutoffAhead = 96f;

    private HuntRules(){}

    /** Сколько тиков юнит этого игрока должен пробыть без прикрытия, чтобы начать на него охоту. */
    public static float exposure(boolean building){
        return building ? builderExposure : exposure;
    }

    /**
     * Через сколько тиков юнит со скоростью speed догонит добычу, если та не свернёт.
     *
     * @param dx добыча относительно охотника
     * @param vx скорость добычи
     * @return не больше maxLead; столько же, если не догнать вовсе
     */
    public static float leadTime(float dx, float dy, float vx, float vy, float speed){
        float a = vx * vx + vy * vy - speed * speed, b = 2f * (dx * vx + dy * vy), c = dx * dx + dy * dy;
        if(c <= 0f) return 0f;
        float time = -1f;
        if(Math.abs(a) < 1e-4f){
            if(b < 0f) time = -c / b;
        }else{
            float disc = b * b - 4f * a * c;
            if(disc >= 0f){
                float root = (float)Math.sqrt(disc);
                float first = (-b - root) / (2f * a), second = (-b + root) / (2f * a);
                float low = Math.min(first, second), high = Math.max(first, second);
                time = low > 0f ? low : high;
            }
        }
        return time > 0f ? Math.min(time, maxLead) : maxLead;
    }
}
