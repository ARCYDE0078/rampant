import rampant.logic.*;

/** Проверки арифметики дразнилок. Характеристики в проверках - уклонения с Эрекира и Погибели. */
public class TeaseUnitTests{
    private static final float speed = 1.8f, accel = 0.09f, drag = 0.07f, hitSize = 11f;

    static void run(){
        who();
        moving();
        shots();
        missiles();
        arc();
        tactic();
    }

    private static void who(){
        ok("уклонение годится", TeaseRules.dodger(speed, hitSize));
        ok("медленный не годится", !TeaseRules.dodger(1.1f, hitSize));
        ok("толстый не годится", !TeaseRules.dodger(2f, 30f));
        ok("из никого никого и не выйдет", TeaseRules.count(0) == 0);
        ok("из одного - один", TeaseRules.count(1) == 1);
        ok("из десяти - один", TeaseRules.count(10) == 1);
        ok("из пятнадцати - двое", TeaseRules.count(15) == 2);
        ok("из сорока - четверо", TeaseRules.count(40) == 4);
    }

    private static void moving(){
        float cruise = TeaseRules.cruise(speed, accel, drag);
        near("ход уклонения чуть меньше паспортного: так считает движок", cruise, speed * (1f - drag));
        near("не успел развернуться - никуда не делся", TeaseRules.swerve(speed, accel, drag, 0f), 0f);
        float quarter = TeaseRules.swerve(speed, accel, drag, 15f), half = TeaseRules.swerve(speed, accel, drag, 30f),
            second = TeaseRules.swerve(speed, accel, drag, 60f);
        ok("чем дольше летит снаряд, тем дальше уходим от прицела (" + quarter + ", " + half + ", " + second + ")",
            quarter > 0f && half > quarter * 2f && second > half * 2f);
        ok("но не дальше, чем если бы с первого мига ехали обратно", second < cruise * 2f * 60f);
    }

    private static void shots(){
        near("одиночный снаряд без взрыва", TeaseRules.need(0f, hitSize, 8f, 200f, 0f), 5.5f + 4f + 4f);
        near("взрыв добавляет свой радиус", TeaseRules.need(30f, hitSize, 8f, 200f, 0f), 30f + 13.5f);
        near("веер расходится с расстоянием", TeaseRules.need(0f, hitSize, 8f, 100f, 60f), 13.5f + 50f);
        ok("редкий прямой выстрел - можно", TeaseRules.dodgeable(40f, 0f, 30f, 20f));
        ok("слишком частый - нет", !TeaseRules.dodgeable(TeaseRules.minReload - 1f, 0f, 30f, 20f));
        ok("наводящийся - нет", !TeaseRules.dodgeable(40f, 0.1f, 30f, 20f));
        ok("не успеваем уйти - нет", !TeaseRules.dodgeable(40f, 0f, 19f, 20f));
    }

    private static void missiles(){
        float need = TeaseRules.need(65f, hitSize, 10f, 0f, 0f);
        float lead = TeaseRules.jink(speed, accel, drag, need, 4.6f, 0.25f, 330f);
        ok("от ракеты Погибели уклонение уходит рывком за " + lead + " тиков до удара", lead > 20f && lead < 120f);
        ok("от вёрткой ракеты не уйти", TeaseRules.jink(speed, accel, drag, need, 4.6f, 10f, 330f) < 0f);
        ok("медленному не уйти", TeaseRules.jink(0.5f, accel, drag, need, 4.6f, 0.25f, 330f) < 0f);
        ok("ракета выдохнется раньше, чем успеем рвануть, - не считается",
            TeaseRules.jink(speed, accel, drag, need, 4.6f, 0.25f, 10f) < 0f);
    }

    private static void arc(){
        near("против часовой от середины - плюс", TeaseRules.offset(10f, 40f), 30f);
        near("по часовой - минус", TeaseRules.offset(40f, 10f), -30f);
        near("через ноль градусов, плюс", TeaseRules.offset(350f, 20f), 30f);
        near("через ноль градусов, минус", TeaseRules.offset(20f, 350f), -30f);
        near("углы за кругом приводятся", TeaseRules.offset(-340f, 380f), 0f);
        near("отрицательная середина дуги", TeaseRules.offset(-45f, 300f), -15f);

        ok("едем вперёд - разворачиваемся назад", TeaseRules.turn(1f, 1) == -1);
        ok("едем назад - разворачиваемся вперёд", TeaseRules.turn(-1f, -1) == 1);
        ok("уже разворачиваемся (ход ещё прежний) - продолжаем", TeaseRules.turn(1f, -1) == -1);
        ok("стоим - куда ехали, туда и едем", TeaseRules.turn(0.1f, -1) == -1 && TeaseRules.turn(-0.1f, 1) == 1);

        near("у ближней турели дугу меряют градусами", TeaseRules.edge(100f, false), TeaseRules.halfArc);
        near("и с выстрелом в воздухе - тоже", TeaseRules.edge(100f, true), TeaseRules.hardArc);
        near("у дальней - длиной", TeaseRules.edge(500f, false), (float)Math.toDegrees(TeaseRules.halfLength / 500f));
        near("а пока снаряд летит, вдвое дальше", TeaseRules.edge(500f, true),
            (float)Math.toDegrees(TeaseRules.halfLength * 2f / 500f));

        ok("полуживого дразнить не берут", !TeaseRules.healthy(0.5f, false));
        ok("а уже дразнящий продолжает", TeaseRules.healthy(0.5f, true));
        ok("пока совсем не плох", !TeaseRules.healthy(0.4f, true));
        ok("целого берут", TeaseRules.healthy(0.9f, false));
        ok("слабый посторонний огонь терпим", TeaseRules.bearable(50f, 600f));
        ok("сильный - нет", !TeaseRules.bearable(100f, 600f));
    }

    private static void tactic(){
        ok("открывается после десанта и раньше клещей", Tactic.airdrop.threshold < Tactic.tease.threshold
            && Tactic.tease.threshold < Tactic.pincers.threshold);
        ok("написана и открывается на своём пороге", Tactic.tease.ready
            && !Tactic.tease.unlockedAt(Tactic.tease.threshold - 1f) && Tactic.tease.unlockedAt(Tactic.tease.threshold));
    }

    private static void ok(String name, boolean value){
        UnitTests.ok("дразнилка: " + name, value);
    }

    private static void near(String name, float actual, float expected){
        UnitTests.ok("дразнилка: " + name + " (получено " + actual + ", ждали " + expected + ")",
            Math.abs(actual - expected) < 0.01f);
    }
}
