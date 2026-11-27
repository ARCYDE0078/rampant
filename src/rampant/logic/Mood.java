package rampant.logic;

/**
 * Настроение врага на несколько волн. Оно не открывает тактик - только меняет, как охотно и как смело
 * враг пользуется уже изученными. Чистая Java.
 */
public enum Mood{
    //      манёвры доход клещи налёт десант паузы сбор  доля  упрямство
    /** Затишье: идут без выкрутасов и копят очки на потом. */
    calm(     false, 1f,   1f,   1f,   1f,    1f,   1f,   0.8f, 1f),
    /** Обычная атака: всё как есть. */
    attack(   true,  1f,   1f,   1f,   1f,    1f,   1f,   0.8f, 1f),
    /** Охота за производством: налёты и десант дешевле и чаще. */
    raids(    true,  1f,   1.5f, 0.5f, 0.5f,  0.5f, 1f,   0.8f, 1f),
    /** Осада: копятся обстоятельнее, отходят раньше, охотнее берут в клещи. */
    siege(    true,  1f,   0.5f, 1f,   1f,    1f,   1.5f, 0.9f, 0.7f),
    /** Натиск: двойной доход, долго не ждут и упрямо лезут вперёд. */
    onslaught(true,  2f,   1f,   1f,   1f,    1f,   0.5f, 0.6f, 1.35f);

    /** Можно ли вообще затевать клещи, налёты и десант. */
    public final boolean maneuvers;
    public final float income;
    private final float pincerPrice, raidPrice, dropPrice;
    /** Множители паузы между налётами и терпения при сборе. */
    public final float raidCooldown, patience;
    /** Какой доли отряда достаточно, чтобы ударить, не дожидаясь остальных. */
    public final float readyShare;
    /** Во сколько раз большие потери нужны, чтобы отступить: меньше единицы - берегут себя. */
    public final float nerve;

    Mood(boolean maneuvers, float income, float pincerPrice, float raidPrice, float dropPrice,
         float raidCooldown, float patience, float readyShare, float nerve){
        this.maneuvers = maneuvers;
        this.income = income;
        this.pincerPrice = pincerPrice;
        this.raidPrice = raidPrice;
        this.dropPrice = dropPrice;
        this.raidCooldown = raidCooldown;
        this.patience = patience;
        this.readyShare = readyShare;
        this.nerve = nerve;
    }

    public float priceOf(Maneuver maneuver){
        switch(maneuver){
            case pincers: return pincerPrice;
            case raid: return raidPrice;
            default: return dropPrice;
        }
    }
}
