import rampant.logic.*;

/** Проверки правил уклонения: путь снаряда, зона взрыва, успевает ли юнит выйти и куда выгоднее. */
public class DodgeUnitTests{
    static void run(){
        ok("без торможения снаряд пролетает скорость × время", close(DodgeRules.travel(40f, 0f), 40f));
        //то же, что игра делает по тику: скорость умножается на (1 - drag)
        float speed = 1f, path = 0f;
        for(int i = 0; i < 30; i++){
            path += speed;
            speed *= 1f - 0.05f;
        }
        ok("с торможением - сумма убывающих шагов", close(DodgeRules.travel(30f, 0.05f), path));
        ok("уже упавший никуда не летит", DodgeRules.travel(0f, 0f) == 0f && DodgeRules.travel(-3f, 0.1f) == 0f);

        float radius = DodgeRules.danger(19f, 8f);
        ok("зона опаснее радиуса взрыва на половину толщины и запас", radius > 23f && radius < 30f);
        ok("за 80 тиков кинжал успевает выйти даже из центра", DodgeRules.reach(0.5f, 80f) >= radius);
        ok("а за 20 тиков - нет", DodgeRules.reach(0.5f, 20f) < radius);
        ok("без времени почти никуда не уйти", DodgeRules.reach(0.5f, 0f) < 4f && DodgeRules.reach(0.5f, -9f) < 4f);

        ok("из центра идти ровно радиус", close(DodgeRules.exit(0f, 0f, 1f, 0f, 30f), 30f));
        ok("от центра - остаток", close(DodgeRules.exit(10f, 0f, 1f, 0f, 30f), 20f));
        ok("через центр - дальше", close(DodgeRules.exit(10f, 0f, -1f, 0f, 30f), 40f));
        ok("вбок - по катету", close(DodgeRules.exit(18f, 0f, 0f, 1f, 30f), 24f));
        ok("снаружи идти не надо", DodgeRules.exit(31f, 0f, -1f, 0f, 30f) == 0f);

        ok("в центре накрывает, за краем - нет", DodgeRules.hits(0f, 0f, 26f) && !DodgeRules.hits(27f, 0f, 26f));

        //снаряд на опережение: юнит ещё снаружи, а своим ходом придёт в самый центр
        float px = -27f, reach = 26f;
        ok("прямо - под взрыв", DodgeRules.hits(px + reach, 0f, 26f));
        ok("переждать - цел", !DodgeRules.hits(px, 0f, 26f));
        float cos = (float)Math.cos(Math.toRadians(67.5)), sin = (float)Math.sin(Math.toRadians(67.5));
        ok("наискось - цел и продвинулся", !DodgeRules.hits(px + cos * reach, sin * reach, 26f) && cos * reach > 8f);

        ok("продвинуться лучше, чем ждать", DodgeRules.score(10f, 0f) > DodgeRules.score(0f, 0f));
        ok("ждать лучше, чем пятиться", DodgeRules.score(0f, 0f) > DodgeRules.score(-10f, 0f));
        ok("стоящему - кратчайший выход", DodgeRules.score(0f, 10f) > DodgeRules.score(0f, 25f));
        ok("идущему - выход по пути, пусть и чуть длиннее", DodgeRules.score(20f, 35f) > DodgeRules.score(-20f, 20f));

        ok("ожидание тратит терпение целиком", close(DodgeRules.spend(10f, 1f, 0f), 11f));
        ok("пятиться - вдвое дороже ожидания", close(DodgeRules.spend(10f, 1f, -1f), 12f)
            && close(DodgeRules.spend(10f, 1f, -1.5f), 12f));
        ok("уходя вдоль своей дороги, не теряешь ничего", close(DodgeRules.spend(10f, 1f, 1f), 10f)
            && close(DodgeRules.spend(10f, 1f, 1.2f), 10f));
        ok("наискось - часть", close(DodgeRules.spend(10f, 2f, 0.5f), 11f));
        ok("выше предела не копится", DodgeRules.spend(DodgeRules.patience - 0.5f, 5f, 0f) == DodgeRules.patience);
        ok("спокойная ходьба терпение возвращает", DodgeRules.rest(10f, 4f) < 10f && DodgeRules.rest(1f, 100f) == 0f);

        //без перерывов в обстреле: уклоняется, пока терпит, потом идёт напролом, пока не наверстает
        float spent = 0f;
        boolean fed = false;
        int lost = 0;
        for(int t = 0; t < 6000; t++){
            if(!fed){
                lost++;
                spent = DodgeRules.spend(spent, 1f, 0f);
                fed = spent >= DodgeRules.patience;
            }else{
                spent = DodgeRules.rest(spent, 1f);
                fed = spent > 0f;
            }
        }
        ok("под непрерывным огнём в пути теряется не больше половины", lost > 2000 && lost <= 3120);

        //даже если каждый уход - назад, дорога всё равно идёт вперёд
        spent = 0f;
        fed = false;
        float walked = 0f;
        for(int t = 0; t < 6000; t++){
            if(!fed){
                walked -= 1f;
                spent = DodgeRules.spend(spent, 1f, -1f);
                fed = spent >= DodgeRules.patience;
            }else{
                walked += 1f;
                spent = DodgeRules.rest(spent, 1f);
                fed = spent > 0f;
            }
        }
        ok("и отходя только назад, отряд продвигается", walked > 1500f);
    }

    private static boolean close(float a, float b){
        return Math.abs(a - b) < 0.05f;
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
