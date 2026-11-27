package rampant.squad;

import arc.struct.*;
import mindustry.gen.*;
import rampant.logic.*;

/**
 * Залпы: желающие выстрелить из залпового орудия подают заявки, а раз в кадр по заявкам прошлого
 * кадра решается, кому стрелять. Решение принимается до обновления юнитов, поэтому вся группа
 * получает разрешение и стреляет в одном и том же кадре.
 */
public final class Volleys{
    /** Заявка одного стрелка; живёт вместе с его ИИ. */
    public static final class Seat extends VolleyRules.Seat{
        /** Номер кадра последней заявки; -2 - не подавалась. */
        private long asked = -2;
    }

    private final Seq<Seat> seats = new Seq<>();
    private VolleyRules.Seat[] batch = new VolleyRules.Seat[16];
    private long frame;

    /**
     * Стрелок сообщает каждый кадр, пока у него есть цель.
     *
     * @param ready заряжен и наведён
     * @param patience сколько готов ждать отставших
     * @return true - можно стрелять
     */
    public boolean ask(Seat seat, Unit unit, boolean ready, float patience){
        boolean continued = seat.asked == frame - 1;
        //пропустил кадр (терял цель) - ожидание и разрешение начинаются заново
        if(!continued){
            seat.waited = 0f;
            seat.go = false;
        }
        boolean allowed = seat.go;
        seat.x = unit.x;
        seat.y = unit.y;
        seat.team = unit.team.id;
        seat.ready = ready;
        seat.patience = patience;
        seat.asked = frame;
        seats.add(seat);
        return allowed;
    }

    /** Раз в кадр, до обновления юнитов. */
    public void update(float delta){
        int count = seats.size;
        if(count > batch.length) batch = new VolleyRules.Seat[count * 2];
        for(int i = 0; i < count; i++) batch[i] = seats.get(i);
        VolleyRules.release(batch, count);
        for(int i = 0; i < count; i++){
            VolleyRules.Seat seat = batch[i];
            seat.waited = seat.ready && !seat.go ? seat.waited + delta : 0f;
            //не держим ссылки на заявки погибших
            batch[i] = null;
        }
        seats.clear();
        frame++;
    }

    public void reset(){
        seats.clear();
        //все прежние заявки перестают считаться свежими
        frame += 2;
    }
}
