import rampant.intel.*;
import rampant.logic.*;

/** Проверки частей на чистой Java. Запуск: devtest/unit.sh */
public class UnitTests{
    private static int passed, failed;

    public static void main(String[] args){
        learning();
        grid();
        tactics();
        extraTests();
        System.out.println("ИТОГ: " + passed + " прошло, " + failed + " упало");
        if(failed > 0) System.exit(1);
    }

    /** Место под проверки следующих этапов. */
    private static void extraTests(){
    }

    private static void learning(){
        eq("кампания: казуальная", Learning.campaignDifficulty(0), 0.25f);
        eq("кампания: нормальная", Learning.campaignDifficulty(2), 1f);
        eq("кампания: истребляющая", Learning.campaignDifficulty(4), 2f);
        eq("кампания: номер за краем", Learning.campaignDifficulty(99), 2f);

        ok("сектор: низкая", Learning.sectorTier(0f) == 0 && Learning.sectorTier(0.24f) == 0);
        ok("сектор: средняя/высокая", Learning.sectorTier(0.25f) == 1 && Learning.sectorTier(0.5f) == 2);
        ok("сектор: угроза 1.0 и выше = истребляющая", Learning.sectorTier(1f) == 4 && Learning.sectorTier(3f) == 4);
        eq("множитель низкого сектора", Learning.sectorMultiplier(0), 0.8f);
        eq("множитель истребляющего сектора", Learning.sectorMultiplier(4), 1.3f);

        eq("0 игроков = 1 игрок", Learning.players(0), 1f);
        eq("3 игрока", Learning.players(3), 1.5f);
        eq("10 игроков - потолок", Learning.players(10), 2f);

        ok("авто на нормальной = поблажка", Learning.resolve(AttemptMode.auto, 2) == AttemptMode.mercy);
        ok("авто на тяжёлой = помнит", Learning.resolve(AttemptMode.auto, 3) == AttemptMode.remember);
        ok("явный режим не подменяется", Learning.resolve(AttemptMode.ignore, 4) == AttemptMode.ignore);
        ok("неверный номер режима = авто", AttemptMode.byIndex(-1) == AttemptMode.auto && AttemptMode.byIndex(9) == AttemptMode.auto);

        eq("помнит: 1-я попытка", Learning.attempts(AttemptMode.remember, 1), 1f);
        eq("помнит: 3-я попытка", Learning.attempts(AttemptMode.remember, 3), 1.2f);
        eq("помнит: потолок", Learning.attempts(AttemptMode.remember, 20), 1.5f);
        eq("поблажка: 2-я попытка ещё без неё", Learning.attempts(AttemptMode.mercy, 2), 1f);
        eq("поблажка: 3-я попытка", Learning.attempts(AttemptMode.mercy, 3), 0.9f);
        eq("поблажка: дно", Learning.attempts(AttemptMode.mercy, 20), 0.5f);
        eq("не влияет", Learning.attempts(AttemptMode.ignore, 7), 1f);

        eq("общий потолок", Learning.total(2f, 1.3f, 2f, 1.5f), 3f);
        eq("обычное произведение", Learning.total(1.5f, 1.2f, 1f, 1f), 1.8f);

        eq("память: 1-я попытка", Learning.carriedXp(AttemptMode.remember, 1, 800f), 0f);
        eq("память: 2-я попытка", Learning.carriedXp(AttemptMode.remember, 2, 800f), 200f);
        eq("память: при поблажке нет", Learning.carriedXp(AttemptMode.mercy, 5, 800f), 0f);
    }

    private static void grid(){
        IntelGrid g = new IntelGrid(200, 130);
        ok("размер сетки с округлением вверх", g.width == 50 && g.height == 33 && g.length == 50 * 33);
        ok("тайл (0,0) - клетка 0", g.cellX(0f) == 0 && g.cellY(0f) == 0);
        ok("тайл 3 - клетка 0, тайл 4 - клетка 1", g.cellX(3 * 8f) == 0 && g.cellX(4 * 8f) == 1);
        ok("за краями прижимается", g.cellX(-500f) == 0 && g.cellX(100000f) == 49);
        eq("центр клетки 0 - между тайлами 1 и 2", IntelGrid.center(0), 12f);

        //круг: все клетки с центром внутри получили значение, все снаружи - нет
        float x = 800f, y = 500f, radius = 170f;
        g.addDisc(g.ground, x, y, radius, 0f, 5f);
        boolean exact = true;
        for(int cy = 0; cy < g.height; cy++){
            for(int cx = 0; cx < g.width; cx++){
                float dx = IntelGrid.center(cx) - x, dy = IntelGrid.center(cy) - y;
                boolean own = cx == g.cellX(x) && cy == g.cellY(y);
                boolean inside = Math.sqrt(dx * dx + dy * dy) <= radius || own;
                float v = g.ground[cx + cy * g.width];
                if(inside ? v != 5f : v != 0f) exact = false;
            }
        }
        ok("круг закрашен ровно по радиусу", exact);

        IntelGrid.clear(g.ground);
        g.addDisc(g.ground, x, y, 290f, 100f, 1f);
        eq("кольцо: в мёртвой зоне пусто", g.sample(g.ground, x, y), 0f);
        eq("кольцо: в рабочей зоне есть", g.sample(g.ground, x + 200f, y), 1f);
        eq("кольцо: дальше дальности пусто", g.sample(g.ground, x + 340f, y), 0f);

        IntelGrid.clear(g.ground);
        g.addDisc(g.ground, x, y, 1f, 0f, 2f);
        g.addDisc(g.ground, x, y, 1f, 0f, 2f);
        eq("крошечный радиус красит свою клетку и складывается", g.sample(g.ground, x, y), 4f);

        IntelGrid.clear(g.ground);
        g.addDisc(g.ground, 0f, 0f, 500f, 0f, 1f);
        g.addDisc(g.ground, 199 * 8f, 129 * 8f, 500f, 0f, 1f);
        g.addDisc(g.ground, -4000f, -4000f, 100f, 0f, 1f);
        ok("круги у краёв и за картой не падают", IntelGrid.max(g.ground) >= 1f);

        IntelGrid.clear(g.deaths);
        g.deaths[0] = 10f;
        g.deaths[1] = 0.08f;
        IntelGrid.decay(g.deaths, 0.5f);
        eq("затухание", g.deaths[0], 5f);
        eq("мелкий хвост обнуляется", g.deaths[1], 0f);
    }

    private static void tactics(){
        float last = 0f;
        boolean ascending = true;
        for(Tactic t : Tactic.values()){
            if(t.threshold <= last) ascending = false;
            last = t.threshold;
        }
        ok("пороги тактик идут по возрастанию", ascending);

        boolean consistent = true;
        for(Tactic t : Tactic.values()){
            float at = t.threshold;
            if(t.unlockedAt(at - 1f)) consistent = false;
            if(t.unlockedAt(at) != t.ready) consistent = false;
            if(t.crossed(at - 1f, at) != t.ready) consistent = false;
            if(t.crossed(at, at + 100f) || t.crossed(0f, at - 1f)) consistent = false;
        }
        ok("тактика открывается ровно на пороге, и только готовая", consistent);
    }

    private static void ok(String name, boolean value){
        if(value){
            passed++;
        }else{
            failed++;
            System.out.println("УПАЛО: " + name);
        }
    }

    private static void eq(String name, float actual, float expected){
        if(Math.abs(actual - expected) < 0.0001f){
            passed++;
        }else{
            failed++;
            System.out.println("УПАЛО: " + name + " - получено " + actual + ", ждали " + expected);
        }
    }
}
