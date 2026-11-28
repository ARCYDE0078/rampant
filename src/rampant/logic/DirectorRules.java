package rampant.logic;

/** Директор: доход очков, цены манёвров, чему враг учится на их исходах и как сменяются настроения. Чистая Java. */
public final class DirectorRules{
    /** С таким запасом враг начинает: иначе первые клещи после «враг научился» пришлось бы долго ждать. */
    public static final float startPoints = 4f;
    /** Больше не копится: долгая передышка не должна обернуться пятью манёврами разом. */
    public static final float maxPoints = 12f;
    /** За каждую волну и за каждую минуту игры (до множителя настроения). */
    public static final float waveIncome = 2f, minuteIncome = 1f;
    public static final float minuteTicks = 3600f;

    /** Удачный манёвр дешевеет, провальный дорожает... */
    public static final float successFactor = 0.85f, failureFactor = 1.2f;
    /** ...в этих пределах: совсем бесплатным или навсегда забытым ни один не становится. */
    public static final float minFactor = 0.6f, maxFactor = 1.6f;
    /** Какая часть выученного отклонения сохраняется после волны: оборона игрока меняется. */
    public static final float keepPerWave = 0.9f;

    /** Раньше этой волны натиска не бывает. */
    public static final int onslaughtWave = 10;
    /** Сколько волн держится самое первое настроение. */
    public static final int firstWaves = 2;
    /** Веса настроений в порядке {@link Mood}. */
    private static final float[] weights = {1.5f, 4f, 2f, 2f, 1.5f};

    private DirectorRules(){}

    public static float price(Maneuver maneuver, Mood mood, float learned){
        return maneuver.basePrice * mood.priceOf(maneuver) * learned;
    }

    public static float learn(float factor, boolean success){
        return clampFactor(factor * (success ? successFactor : failureFactor));
    }

    public static float relax(float factor){
        return 1f + (factor - 1f) * keepPerWave;
    }

    public static float clampFactor(float factor){
        return factor >= minFactor ? Math.min(factor, maxFactor) : minFactor;
    }

    /**
     * Сколько волн продержится настроение.
     *
     * @param roll случайное число от 0 до 1
     */
    public static int duration(Mood mood, float roll){
        int shortest = mood == Mood.calm ? 1 : 2;
        return roll < 0.5f ? shortest : shortest + 1;
    }

    /** Может ли это настроение прийти на смену прежнему. */
    public static boolean allowed(Mood mood, Mood previous, int wave, boolean canRaid, boolean merciless){
        if(mood == previous) return false;
        if(mood == Mood.calm) return !merciless;
        if(mood == Mood.raids) return canRaid;
        return mood != Mood.onslaught || wave >= onslaughtWave;
    }

    /**
     * Следующее настроение.
     *
     * @param wave номер волны
     * @param roll случайное число от 0 до 1
     * @param canRaid умеет ли уже враг ходить в налёты или перевозить войска
     * @param merciless в беспощадном режиме затиший не бывает
     */
    public static Mood next(Mood previous, int wave, float roll, boolean canRaid, boolean merciless){
        //после натиска - передышка, чтобы игрок успел отстроиться
        if(previous == Mood.onslaught && !merciless) return Mood.calm;

        Mood[] moods = Mood.values();
        float total = 0f;
        for(Mood mood : moods){
            if(allowed(mood, previous, wave, canRaid, merciless)) total += weights[mood.ordinal()];
        }
        float left = roll * total;
        Mood last = Mood.attack;
        for(Mood mood : moods){
            if(!allowed(mood, previous, wave, canRaid, merciless)) continue;
            last = mood;
            left -= weights[mood.ordinal()];
            if(left < 0f) break;
        }
        return last;
    }
}
