package rampant.logic;

/**
 * Щитоносцы впереди. Юнит с дуговым щитом на лбу идёт первым, и остальные его пропускают; щит сбит -
 * он уходит им за спину, а набрав заряд, снова выходит вперёд.
 * Чистая Java без движка. Расстояния - в мировых единицах (8 - одна клетка), «шаги» - клетки дороги.
 */
public final class VanguardRules{
    /** Дуга уже этого (в градусах) никого за собой не прикроет. */
    public static final float minArc = 45f;
    /**
     * С какой долей заряда щитоносец возвращается вперёд. Полного ждать долго (у Тексты - почти минуту),
     * а с первыми же крохами щит тут же сбили бы снова.
     */
    public static final float restoreShare = 0.4f;
    /** Своих дальше этого строй не касается: они заняты своим. */
    public static final float reach = 240f;
    /** На столько шагов щитоносец должен быть ближе к цели, чтобы считаться впереди. */
    public static final int frontSteps = 3;
    /** Оторвавшись даже от самого переднего из своих больше чем на столько шагов, щитоносец их ждёт. */
    public static final int leadSteps = 10;
    /** На столько шагов позади самого заднего щитоносец со сбитым щитом уже «в тылу»... */
    public static final int rearSteps = 2;
    /** ...а отстав ещё больше чем на столько, догоняет своих по дороге. */
    public static final int slackSteps = 4;
    /** Зазор между щитоносцем и тем, за чью спину он встаёт, сверх их толщины. */
    public static final float rearGap = 16f;
    /**
     * С какой скоростью идёт тот, кто пропускает вперёд (и щитоносец, ждущий своих). Не стоит: в узком
     * проходе он запер бы того, кого ждёт.
     */
    public static final float slowPace = SpreadRules.slowPace;

    private VanguardRules(){}

    /**
     * С какой долей своей скорости идти, пока у щитоносца сбит щит: не быстрее него. Иначе отряд убежал бы,
     * и вернувшийся щит так и не оказался бы впереди.
     */
    public static float matching(float bearerSpeed, float ownSpeed){
        return ownSpeed <= bearerSpeed ? 1f : Math.max(slowPace, bearerSpeed / ownSpeed);
    }

    /**
     * Прикрывает ли такой щит перёд.
     *
     * @param offset на сколько градусов середина дуги повёрнута от направления взгляда
     */
    public static boolean front(float max, float angle, float offset){
        return max > 0f && angle >= minArc && Math.abs(TeaseRules.offset(0f, offset)) < angle / 2f;
    }

    /** Считается ли щит сбитым: с нуля и до тех пор, пока заряд не наберётся снова. */
    public static boolean down(boolean was, float charge, float max){
        return was ? charge < max * restoreShare : charge <= 0f;
    }

    /** Ждать ли щитоносцу своих: nearest - шагов до цели у самого переднего из них, mine - у него самого. */
    public static boolean tooFar(int nearest, int mine){
        return nearest - mine > leadSteps;
    }

    /** Впереди ли щитоносец (ему идти shield шагов) того, кому идти mine шагов. */
    public static boolean ahead(int shield, int mine){
        return mine - shield >= frontSteps;
    }

    /** Где щитоносец со сбитым щитом относительно самого заднего из своих. */
    public static Rear rear(int mine, int tail){
        int behind = mine - tail;
        return behind < rearSteps ? Rear.fallBack : behind <= rearSteps + slackSteps ? Rear.stay : Rear.follow;
    }

    public enum Rear{
        /** Ещё не за спинами - отходит. */
        fallBack,
        /** На месте: стоит, пока свои не уйдут вперёд. */
        stay,
        /** Отстал - догоняет по дороге. */
        follow
    }
}
