import rampant.logic.*;

/** Проверки правил залпа: кому из стоящих рядом пора стрелять. */
public class VolleyUnitTests{
    static void run(){
        ok("ворон (заряд 80, перезарядка 350) стреляет залпом", VolleyRules.charged(80f, 350f));
        ok("вела (39 и 155) и быстрые орудия - нет",
            !VolleyRules.charged(39f, 155f) && !VolleyRules.charged(80f, 239f) && !VolleyRules.charged(59f, 350f)
            && !VolleyRules.charged(0f, 30f));
        ok("пороги залпового орудия включительны", VolleyRules.charged(60f, 240f));
        ok("терпения хватает на перезарядку с запасом", VolleyRules.patience(350f) == 410f);

        VolleyRules.Seat[] seats = {seat(0f, 0f, true)};
        ok("одинокий готовый стреляет сразу", go(seats).equals("1"));

        seats = new VolleyRules.Seat[]{seat(0f, 0f, true), seat(100f, 0f, false)};
        ok("стоящие рядом ждут неготового", go(seats).equals("00"));
        seats[1].ready = true;
        ok("а как готовы все - бьют разом", go(seats).equals("11"));

        seats = new VolleyRules.Seat[]{seat(0f, 0f, true), seat(201f, 0f, false)};
        ok("дальнего не ждут", go(seats).equals("10"));
        seats[1].x = 200f;
        ok("а на самой границе ещё ждут", go(seats).equals("00"));

        //крайние друг от друга дальше связи, но связаны через среднего
        seats = new VolleyRules.Seat[]{seat(0f, 0f, true), seat(150f, 0f, true), seat(300f, 0f, false)};
        ok("цепочка - одна группа", go(seats).equals("000"));
        //средний подан последним: две отдельные группы должны слиться через него
        seats = new VolleyRules.Seat[]{seat(0f, 0f, true), seat(300f, 0f, false), seat(150f, 0f, true)};
        ok("и в любом порядке заявок", go(seats).equals("000"));
        seats[1].ready = true;
        ok("вся цепочка стреляет вместе", go(seats).equals("111"));

        seats = new VolleyRules.Seat[]{seat(0f, 0f, true), seat(10f, 0f, false)};
        seats[1].team = 2;
        ok("чужую команду не ждут", go(seats).equals("10"));

        seats = new VolleyRules.Seat[]{seat(0f, 0f, false), seat(50f, 0f, true), seat(100f, 0f, true)};
        seats[1].waited = 409f;
        ok("пока терпение не вышло, ждут", go(seats).equals("000"));
        seats[1].waited = 410f;
        //первым стоит неготовый: его собственный ответ не должен стать ответом всей группы
        ok("вышло у одного - стреляют все готовые, без отставшего", go(seats).equals("011"));
        seats[1].waited = 0f;
        ok("прошлое решение на следующее не влияет", go(seats).equals("000"));

        seats = new VolleyRules.Seat[]{seat(0f, 0f, false)};
        seats[0].waited = 1000f;
        ok("неготовому стрелять не велят", go(seats).equals("0"));

        seats = new VolleyRules.Seat[]{seat(0f, 0f, true), seat(10f, 0f, false)};
        VolleyRules.release(seats, 1);
        ok("берутся только занятые места", seats[0].go);
    }

    private static VolleyRules.Seat seat(float x, float y, boolean ready){
        VolleyRules.Seat seat = new VolleyRules.Seat();
        seat.x = x;
        seat.y = y;
        seat.team = 1;
        seat.ready = ready;
        seat.patience = 410f;
        return seat;
    }

    private static String go(VolleyRules.Seat[] seats){
        VolleyRules.release(seats, seats.length);
        StringBuilder out = new StringBuilder();
        for(VolleyRules.Seat seat : seats) out.append(seat.go ? '1' : '0');
        return out.toString();
    }

    private static void ok(String name, boolean value){
        UnitTests.ok(name, value);
    }
}
