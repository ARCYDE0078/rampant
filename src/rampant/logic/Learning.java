package rampant.logic;

/**
 * Скорость обучения ИИ. Чистая Java без движка - чтобы проверять обычными юнит-тестами.
 * Итог = сложность кампании × сложность сектора × игроки × попытки, но не выше общего потолка.
 */
public final class Learning{
    /** Общий потолок: без него «Истребляющая + 5 игроков + 6-я попытка» открыла бы всё за пару волн. */
    public static final float cap = 3f;
    /** Порядок как в mindustry.game.Difficulty: casual, easy, normal, hard, eradication. */
    private static final float[] campaign = {0.25f, 0.5f, 1f, 1.5f, 2f};
    /** Порядок как у названий сектора в игре: low, medium, high, extreme, eradication. */
    private static final float[] sector = {0.8f, 1f, 1.1f, 1.2f, 1.3f};
    /** Начиная с этого номера в Difficulty враг «помнит» прошлые попытки (hard). */
    public static final int hardOrdinal = 3;
    /** Доля опыта прошлых попыток, с которой начинает «помнящий» враг. */
    public static final float carryShare = 0.25f;

    private Learning(){}

    public static float campaignDifficulty(int ordinal){
        return campaign[clamp(ordinal, 0, campaign.length - 1)];
    }

    /** Та же формула, по которой игра выбирает название угрозы (Sector.displayThreat: шаг 0.25). */
    public static int sectorTier(float threat){
        return clamp((int)(threat / 0.25f), 0, sector.length - 1);
    }

    public static float sectorMultiplier(int tier){
        return sector[clamp(tier, 0, sector.length - 1)];
    }

    /** +25% за каждого игрока сверх первого, не больше ×2. */
    public static float players(int count){
        return Math.min(2f, 1f + 0.25f * (Math.max(count, 1) - 1));
    }

    /** Что на самом деле делает режим «авто» на этой сложности. */
    public static AttemptMode resolve(AttemptMode mode, int difficultyOrdinal){
        if(mode != AttemptMode.auto) return mode;
        return difficultyOrdinal >= hardOrdinal ? AttemptMode.remember : AttemptMode.mercy;
    }

    /** @param attempts номер высадки на сектор, 1 - первая (как SectorInfo.attempts). */
    public static float attempts(AttemptMode resolved, int attempts){
        int n = Math.max(attempts, 1);
        switch(resolved){
            case remember: return Math.min(1.5f, 1f + 0.1f * (n - 1));
            //поблажка с третьей попытки: вторую считаем обычной разведкой боем
            case mercy: return n < 3 ? 1f : Math.max(0.5f, 1f - 0.1f * (n - 2));
            default: return 1f;
        }
    }

    public static float total(float difficulty, float sectorMult, float players, float attempts){
        return Math.min(cap, difficulty * sectorMult * players * attempts);
    }

    /** Опыт, с которым враг начинает новую попытку. На первой высадке памяти не бывает. */
    public static float carriedXp(AttemptMode resolved, int attempts, float remembered){
        if(resolved != AttemptMode.remember || attempts <= 1) return 0f;
        return Math.max(0f, remembered) * carryShare;
    }

    private static int clamp(int v, int min, int max){
        return v < min ? min : v > max ? max : v;
    }
}
