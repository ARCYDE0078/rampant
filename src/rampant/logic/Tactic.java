package rampant.logic;

/**
 * Тактики ИИ и пороги опыта, с которых они открываются (при множителе ×1 волна даёт 100 опыта).
 * ready=false - тактика ещё не написана и не открывается.
 */
public enum Tactic{
    airAvoid(200, true),
    groundAvoid(300, true),
    /** Мину, на которой уже подорвались, вместе с соседними запоминают и обходят. */
    mines(350, true),
    rally(400, true),
    support(500, true),
    /** Стоящие рядом ломают одну мешающую постройку, а не каждый свою стену. */
    breach(550, true),
    callBreach(600, true),
    /** По базе врага бьют - свободные отряды поблизости ненадолго идут отбиваться. */
    guard(650, true),
    /** Там, где недавно полегло много своих, дорога на время дорожает. */
    memory(700, true),
    /** Из-под летящего снаряда артиллерии отходят, если успевают. */
    dodge(750, true),
    retreat(800, true),
    /** Тяжело раненые отходят за спину лекарям, а здоровые идут дальше и принимают огонь на себя. */
    rotation(850, true),
    kiting(900, true),
    /** Стрелки с долгим зарядом, стоя рядом, придерживают огонь и бьют все разом. */
    volley(950, true),
    /** Дальнобойные снимают силовые щиты издалека: купол общим огнём, пробивающие - сразу проектор. */
    shields(975, true),
    novaFlight(1000, true),
    /** Пока обороне несколько секунд не хватает энергии, собравшиеся бьют, не дожидаясь остальных. */
    powerStrike(1100, true),
    transport(1200, true),
    /** Транспорт с пауками везёт их за оборону: к электростанции или подвозу боеприпасов. */
    airdrop(1250, true),
    pincers(1400, true),
    /** Авиация и наземные бьют вместе: пока турели заняты одними, другие не мешкают. */
    combined(1450, true),
    spread(1500, true),
    sabotage(1600, true),
    bait(1700, true),
    /** Несколько быстрых летунов ловят юнит игрока там, где его не прикрывают турели. */
    hunt(1800, true);

    public final int threshold;
    public final boolean ready;

    Tactic(int threshold, boolean ready){
        this.threshold = threshold;
        this.ready = ready;
    }

    public boolean unlockedAt(float xp){
        return unlockedAt(xp, false);
    }

    /** @param all беспощадный режим: порог опыта не нужен, доступно всё написанное */
    public boolean unlockedAt(float xp, boolean all){
        return ready && (all || xp >= threshold);
    }
}
