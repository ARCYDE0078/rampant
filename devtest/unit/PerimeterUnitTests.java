import rampant.logic.*;

/** Проверки арифметики осады с воздуха. Дальности и размеры - как у Разрушения и Подавления. */
public class PerimeterUnitTests{
    static void run(){
        who();
        escort();
        ring();
        places();
        tactic();
    }

    private static void who(){
        ok("Разрушению есть откуда осаждать", PerimeterRules.standoff(469f));
        ok("и Подавлению", PerimeterRules.standoff(361f));
        ok("Затмение подходит слишком близко", !PerimeterRules.standoff(230f));
        ok("безоружный не осаждает", !PerimeterRules.standoff(0f));
    }

    private static void escort(){
        ok("второй уровень - в эскорт", PerimeterRules.escortTier(2));
        ok("и третий", PerimeterRules.escortTier(3));
        ok("первый, четвёртый и неизвестный - нет", !PerimeterRules.escortTier(1)
            && !PerimeterRules.escortTier(4) && !PerimeterRules.escortTier(0));
        ok("из десяти - трое", PerimeterRules.escorts(10) == 3);
        ok("из двадцати - шестеро", PerimeterRules.escorts(20) == 6);
        ok("из семи - двое", PerimeterRules.escorts(7) == 2);
        ok("из одного-двух - всё же один", PerimeterRules.escorts(1) == 1 && PerimeterRules.escorts(2) == 1);
        ok("не из кого - никого", PerimeterRules.escorts(0) == 0 && PerimeterRules.escorts(-1) == 0);
    }

    private static void ring(){
        ok("крупным нужно больше простора", PerimeterRules.spacing(46f, 46f) > PerimeterRules.minSpacing);
        ok("мелким - не меньше наименьшего", PerimeterRules.spacing(9f, 9f) == PerimeterRules.minSpacing);
        ok("простор считается от обоих", PerimeterRules.spacing(46f, 36f) == PerimeterRules.spacing(36f, 46f));

        ok("первым пробуется место с той стороны, откуда летим", PerimeterRules.offset(0) == 0f);
        ok("дальше - по очереди в обе стороны",
            PerimeterRules.offset(1) == 15f && PerimeterRules.offset(2) == -15f && PerimeterRules.offset(3) == 30f);
        boolean[] seen = new boolean[360];
        int distinct = 0;
        boolean widening = true;
        for(int i = 0; i < PerimeterRules.angles; i++){
            float offset = PerimeterRules.offset(i);
            int angle = (Math.round(offset) % 360 + 360) % 360;
            if(!seen[angle]) distinct++;
            seen[angle] = true;
            if(i > 0 && Math.abs(offset) < Math.abs(PerimeterRules.offset(i - 1))) widening = false;
        }
        ok("всё кольцо перебирается без повторов", distinct == PerimeterRules.angles);
        ok("сперва ближние стороны, потом дальние", widening);

        float stand = PerimeterRules.harmlessStand(469f, 16f);
        ok("турель, не бьющую по воздуху, бьют не вплотную", stand > 300f);
        ok("и с запасом внутри своей дальности", stand < KiteRules.outer(469f, 16f));
    }

    private static void places(){
        float near = PerimeterRules.escortDistance(46f, 20f, 0);
        ok("эскорт не налезает на опекаемого", near > (46f + 20f) / 2f);
        ok("и держится вплотную к нему", near < PerimeterRules.leash / 2f);
        ok("второй круг эскорта дальше первого",
            PerimeterRules.escortDistance(46f, 20f, PerimeterRules.flankCount()) > near);

        boolean spread = true;
        for(int i = 0; i < PerimeterRules.flankCount(); i++){
            for(int j = 0; j < i; j++){
                float gap = Math.abs(PerimeterRules.flank(i) - PerimeterRules.flank(j)) % 360f;
                if(Math.min(gap, 360f - gap) < 29f) spread = false;
            }
        }
        ok("в одном круге у каждого своя сторона", spread);
        ok("первое место - прямо за опекаемым", PerimeterRules.flank(0) == 0f);
        ok("места повторяются по кругу",
            PerimeterRules.flank(PerimeterRules.flankCount() + 1) == PerimeterRules.flank(1));
    }

    private static void tactic(){
        ok("осада открывается между энергией и перевозками", Tactic.powerStrike.threshold < Tactic.perimeter.threshold
            && Tactic.perimeter.threshold < Tactic.transport.threshold);
        ok("осаде нужен знающий оборону", Tactic.perimeter.threshold > Tactic.airAvoid.threshold);
    }

    private static void ok(String name, boolean value){
        UnitTests.ok("осада: " + name, value);
    }
}
