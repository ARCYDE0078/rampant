package rampant.util;

/** Замер времени своих обновлений: последнее, сглаженное и худшее значение в миллисекундах. */
public class Perf{
    public static class Timer{
        public final String name;
        public float last, average, worst;
        public int count;

        Timer(String name){
            this.name = name;
        }

        public void add(long nanos){
            last = nanos / 1_000_000f;
            average = count == 0 ? last : average + (last - average) * 0.1f;
            if(last > worst) worst = last;
            count++;
        }

        public void reset(){
            last = average = worst = 0f;
            count = 0;
        }
    }

    public final Timer threat = new Timer("threat"), mobile = new Timer("mobile"), value = new Timer("value");
    /** Маршруты: копия карты в игровом потоке и сам расчёт в фоновом (кадры он не задерживает). */
    public final Timer snapshot = new Timer("snapshot"), solve = new Timer("solve");
    /** Пересмотр отрядов (несколько раз в секунду). */
    public final Timer squads = new Timer("squads");
    public final Timer[] all = {threat, mobile, value, squads, snapshot, solve};

    public void reset(){
        for(Timer t : all) t.reset();
    }
}
