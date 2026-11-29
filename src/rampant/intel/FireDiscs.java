package rampant.intel;

import java.util.Arrays;

/**
 * Снимок огня турелей по земле для прокладки дорог: у каждой турели круг (у артиллерии - кольцо вокруг
 * мёртвой зоны) и урон в секунду. Из него получается тепловая карта по отдельным тайлам: центр тайла
 * (x, y) - точка мира (x*8, y*8). После создания не меняется, поэтому его читает и поток расчёта.
 * Чистая Java.
 */
public final class FireDiscs{
    /** Чисел на турель: x, y, дальний радиус, ближний радиус, урон в секунду. */
    public static final int stride = 5;
    private static final float tile = 8f;
    /** Насколько мелко различать урон при сравнении снимков: шаг - около 3%. */
    private static final double steps = 32.0;

    private final float[] data;
    private final int count;
    private final int[] signature;

    /** @param data по {@link #stride} чисел на турель; массив забирается себе */
    public FireDiscs(float[] data, int count){
        this.data = data;
        this.count = count;
        signature = new int[count * stride];
        for(int i = 0; i < signature.length; i += stride){
            for(int k = 0; k < stride - 1; k++) signature[i + k] = Math.round(data[i + k]);
            signature[i + stride - 1] = (int)Math.round(Math.log1p(data[i + stride - 1]) * steps);
        }
    }

    public int count(){
        return count;
    }

    /** Дают ли два снимка одну и ту же карту: мелкое дрожание урона не в счёт. */
    public boolean same(FireDiscs other){
        return other == this || other != null && Arrays.equals(signature, other.signature);
    }

    /** Урон в секунду в точке мира. */
    public float at(float x, float y){
        float sum = 0f;
        for(int i = 0; i < count * stride; i += stride){
            float dx = x - data[i], dy = y - data[i + 1], d2 = dx * dx + dy * dy;
            float far = data[i + 2], near = data[i + 3];
            if(d2 <= far * far && d2 >= near * near) sum += data[i + 4];
        }
        return sum;
    }

    /**
     * Урон в секунду по тайлам прямоугольника.
     *
     * @param out хотя бы width*height чисел, по строкам; прежнее содержимое прямоугольника стирается
     * @param fromX тайл, с которого начинается прямоугольник
     */
    public void raster(float[] out, int fromX, int fromY, int width, int height){
        Arrays.fill(out, 0, width * height, 0f);
        int lastX = fromX + width - 1, lastY = fromY + height - 1;
        for(int i = 0; i < count * stride; i += stride){
            float x = data[i], y = data[i + 1], far = data[i + 2], near = data[i + 3], dps = data[i + 4];
            if(!(far > 0f)) continue;
            int y0 = Math.max(fromY, ceil((y - far) / tile)), y1 = Math.min(lastY, floor((y + far) / tile));
            for(int ty = y0; ty <= y1; ty++){
                float dy = ty * tile - y, reach2 = far * far - dy * dy;
                if(reach2 < 0f) continue;
                float reach = (float)Math.sqrt(reach2);
                int x0 = Math.max(fromX, ceil((x - reach) / tile)), x1 = Math.min(lastX, floor((x + reach) / tile));
                int row = (ty - fromY) * width - fromX;
                float hole2 = near * near - dy * dy;
                if(near > 0f && hole2 > 0f){
                    float hole = (float)Math.sqrt(hole2);
                    //первый и последний тайлы строго внутри мёртвой зоны
                    int first = floor((x - hole) / tile) + 1, last = ceil((x + hole) / tile) - 1;
                    if(first <= last){
                        add(out, row, x0, Math.min(x1, first - 1), dps);
                        add(out, row, Math.max(x0, last + 1), x1, dps);
                        continue;
                    }
                }
                add(out, row, x0, x1, dps);
            }
        }
    }

    private static void add(float[] out, int row, int from, int to, float dps){
        for(int x = from; x <= to; x++) out[row + x] += dps;
    }

    private static int floor(float v){
        return (int)Math.floor(v);
    }

    private static int ceil(float v){
        return (int)Math.ceil(v);
    }
}
