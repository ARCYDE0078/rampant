package rampant.logic;

/**
 * Дразнилки. Несколько самых вёртких заходят под турель и ездят туда-сюда: она берёт упреждение по
 * тому, как юнит ехал, а он сразу после выстрела разворачивается, и снаряд ложится мимо. Наводящуюся
 * ракету так не обмануть - от неё уходят рывком в последний момент, когда довернуть она уже не успевает.
 * Чистая Java без движка. Расстояния - в мировых единицах (8 - одна клетка), время - в тиках.
 */
public final class TeaseRules{
    /** Такой скорости и такой толщины хватает, чтобы уворачиваться. */
    public static final float minSpeed = 1.4f, maxHitSize = 20f;
    /** Какую долю вёртких в отряде посылают дразнить. */
    public static final float share = 0.1f;
    /** Меньше стольких юнитов в отряде - дразнить незачем: отвлекать огонь не от кого. */
    public static final int minSquad = 3;
    /** Чаще этого турель стреляет - развернуться к следующему выстрелу не успеть. */
    public static final float minReload = 25f;
    /** Самонаводящиеся сильнее этого пули всё равно догонят. */
    public static final float maxHoming = 0.03f;
    /** Запас сверх зоны поражения, чтобы промах был промахом. */
    private static final float clearance = 4f;

    /** Где ездить: доля дальности турели. Чем дальше, тем дольше летит снаряд. */
    public static final float ringShare = 0.88f;
    /** Насколько ближе своего отряда держаться: многие турели бьют по ближайшему. */
    public static final float ahead = 40f;
    /** Насколько дальше своей досягаемости турель от отряда, чтобы уже пора было её дразнить. */
    public static final float approach = 200f;
    /** На сколько градусов в каждую сторону ездить по дуге вокруг турели. */
    public static final float halfArc = 30f;
    /** Пока снаряд в воздухе, за край дуги выезжают до такого угла: повернув, приехали бы под него. */
    public static final float hardArc = 60f;
    /**
     * И не дальше стольких единиц в каждую сторону (вдвое дальше, пока снаряд в воздухе): у дальней
     * турели те же градусы увели бы за сотни клеток от отряда.
     */
    public static final float halfLength = 130f;
    /** Самое дальнее от своих место стоянки: ещё дальше юнит выпал бы из отряда. */
    public static final float leash = 440f;
    /** Развороты чаще этого только топчут на месте. */
    public static final float minTurn = 15f;
    /** Если никто не стреляет, всё равно разворачиваемся через столько тиков. */
    public static final float idleTurn = 90f;
    /** Скорость вдоль дуги, меньше которой считается, что юнит стоит. */
    private static final float still = 0.3f;

    /** Доля здоровья, ниже которой дразнить перестают, и с которой берутся снова. */
    public static final float leaveHealth = 0.45f, joinHealth = 0.7f;
    /** Огонь, от которого не увернуться, должен убивать не быстрее чем за столько секунд. */
    public static final float endurance = 8f;

    /** Рывок от ракеты начинается с этим запасом по времени. */
    private static final float jinkMargin = 1.2f;
    /** Дольше этого вперёд не считаем. */
    private static final int horizon = 600;

    private TeaseRules(){}

    public static boolean dodger(float speed, float hitSize){
        return speed >= minSpeed && hitSize <= maxHitSize;
    }

    /** Сколько из стольких вёртких отправить дразнить. */
    public static int count(int dodgers){
        return dodgers <= 0 ? 0 : Math.max(1, Math.round(dodgers * share));
    }

    /** Скорость после тика, в который приказано ехать со скоростью wanted: так же считает движок. */
    private static float tick(float velocity, float wanted, float speed, float accel, float drag){
        float limit = accel * speed;
        float change = Math.max(-limit, Math.min(limit, wanted - velocity));
        return (velocity + change) * Math.max(0f, 1f - drag);
    }

    /** Установившаяся скорость при таких разгоне и сопротивлении. */
    public static float cruise(float speed, float accel, float drag){
        float velocity = 0f;
        for(int i = 0; i < 240; i++) velocity = tick(velocity, speed, speed, accel, drag);
        return velocity;
    }

    /** Насколько за ticks тиков юнит отстанет от точки, где был бы, не развернись он сейчас на полном ходу. */
    public static float swerve(float speed, float accel, float drag, float ticks){
        float full = cruise(speed, accel, drag), velocity = full, gone = 0f;
        int whole = (int)Math.max(0f, Math.min(ticks, horizon));
        for(int i = 0; i < whole; i++){
            velocity = tick(velocity, -speed, speed, accel, drag);
            gone += full - velocity;
        }
        return gone;
    }

    /**
     * Насколько надо уйти от точки прицела, чтобы выстрел прошёл мимо.
     *
     * @param splash   радиус взрыва
     * @param distance расстояние до турели: на нём расходится веер из нескольких снарядов
     * @param fan      раствор веера в градусах; 0 - стреляет в одну точку
     */
    public static float need(float splash, float hitSize, float bulletSize, float distance, float fan){
        float spread = fan <= 0f ? 0f : distance * (float)Math.sin(Math.toRadians(Math.min(fan, 180f) / 2f));
        return splash + hitSize / 2f + bulletSize / 2f + clearance + spread;
    }

    /** Можно ли уворачиваться от выстрела, разворачиваясь сразу после него. */
    public static boolean dodgeable(float reload, float homing, float swerve, float need){
        return reload >= minReload && homing <= maxHoming && swerve >= need;
    }

    /**
     * За сколько тиков до удара пора рвануть от ракеты, чтобы она уже не успела довернуть: раньше - она
     * повернёт следом, позже - не хватит разгона.
     *
     * @param missile скорость ракеты, turn - её поворот в градусах за тик, lifetime - сколько она летит
     * @return -1 - от такой не уйти
     */
    public static float jink(float speed, float accel, float drag, float need, float missile, float turn, float lifetime){
        float full = cruise(speed, accel, drag), velocity = full, gone = 0f;
        float bend = 0.5f * missile * (float)Math.toRadians(turn);
        int limit = (int)Math.min(lifetime, horizon);
        for(int ticks = 1; ticks <= limit; ticks++){
            velocity = tick(velocity, -speed, speed, accel, drag);
            gone += full - velocity;
            if(gone - bend * ticks * ticks >= need) return ticks * jinkMargin;
        }
        return -1f;
    }

    /**
     * Куда ехать по дуге после выстрела: против нынешнего хода - прицел взят там, куда он ведёт. Уже
     * разворачивающийся (ход ещё прежний, а приказ новый) так и продолжает разворот.
     *
     * @param along скорость вдоль дуги в положительную сторону, side - куда ехали: 1 или -1
     */
    public static int turn(float along, int side){
        if(along > still) return -1;
        if(along < -still) return 1;
        return side;
    }

    /**
     * Насколько угол angle ушёл от середины дуги arc, со знаком: от -180 до 180, плюс - против часовой.
     * (Angles.forwardDistance из движка знак теряет.)
     */
    public static float offset(float arc, float angle){
        float turned = (angle - arc + 180f) % 360f;
        return (turned < 0f ? turned + 360f : turned) - 180f;
    }

    /** Край дуги радиуса radius, в градусах от её середины. */
    public static float edge(float radius, boolean incoming){
        float degrees = incoming ? hardArc : halfArc, length = incoming ? halfLength * 2f : halfLength;
        return Math.min(degrees, (float)Math.toDegrees(length / Math.max(radius, 1f)));
    }

    /** Годится ли с такой долей здоровья: уже дразнящий держится дольше, чем берутся новые. */
    public static boolean healthy(float share, boolean already){
        return share >= (already ? leaveHealth : joinHealth);
    }

    /** Терпим ли огонь dps, от которого не увернуться, при таком здоровье. */
    public static boolean bearable(float dps, float health){
        return dps * endurance <= health;
    }
}
