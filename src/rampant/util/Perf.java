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
    public final Timer[] all = {threat, mobile, value};

    public void reset(){
        for(Timer t : all) t.reset();
    }
}
