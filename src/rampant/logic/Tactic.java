package rampant.logic;

/**
 * Тактики ИИ и пороги опыта, с которых они открываются (при множителе ×1 волна даёт 100 опыта).
 * ready=false - тактика ещё не написана: она не открывается и о ней не пишется сообщение.
 */
public enum Tactic{
    airAvoid(200, false),
    groundAvoid(300, false),
    rally(400, false),
    support(500, false),
    callBreach(600, false),
    retreat(800, false),
    kiting(900, false),
    novaFlight(1000, false),
    transport(1200, false),
    pincers(1400, false),
    spread(1500, false),
    sabotage(1600, false);

    public final int threshold;
    public final boolean ready;

    Tactic(int threshold, boolean ready){
        this.threshold = threshold;
        this.ready = ready;
    }

    public boolean unlockedAt(float xp){
        return ready && xp >= threshold;
    }

    /** Порог пройден именно этим приростом опыта - повод один раз предупредить игрока. */
    public boolean crossed(float before, float after){
        return ready && before < threshold && after >= threshold;
    }
}
