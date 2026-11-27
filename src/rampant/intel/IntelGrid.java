package rampant.intel;

import java.util.Arrays;

/**
 * Слои разведки на крупных клетках (4×4 тайла). Чистая Java без движка.
 * Тайл (x, y) в игре имеет центр в мире (x*8, y*8), поэтому сетка сдвинута на полтайла.
 */
public class IntelGrid{
    public static final int cellTiles = 4;
    public static final float cellSize = cellTiles * 8f;
    private static final float offset = 4f;

    public final int tilesWide, tilesHigh;
    public final int width, height, length;

    /** Урон в секунду турелей по наземным и по воздушным целям в клетке. */
    public final float[] ground, air;
    /** Самый большой радиус взрыва у заряженных турелей, достающих до клетки (с запасом на подход). */
    public final float[] splashGround, splashAir;
    /** То же от юнитов противника: они подвижны, поэтому отдельно от турелей. */
    public final float[] mobileGround, mobileAir;
    /**
     * Угроза турелей, по которой прокладываются пути: растёт сразу, а спадает постепенно. Так турель,
     * у которой на секунду кончились патроны, не открывает врагу «безопасный» проход, и юниты не мечутся.
     */
    public final float[] routeGround, routeAir;
    /** Ценность построек противника - для выбора целей и диверсий. */
    public final float[] value;
    /** Память о недавних потерях, затухает со временем. */
    public final float[] deaths;
    /** Урон в секунду своих турелей по наземным и воздушным целям: под такое прикрытие отступают. */
    public final float[] coverGround, coverAir;
    /** Веса того, что стоит громить налётом (см. {@link RaidIntel}). */
    public final float[] prey;

    public IntelGrid(int tilesWide, int tilesHigh){
        this.tilesWide = tilesWide;
        this.tilesHigh = tilesHigh;
        width = Math.max(1, (tilesWide + cellTiles - 1) / cellTiles);
        height = Math.max(1, (tilesHigh + cellTiles - 1) / cellTiles);
        length = width * height;
        ground = new float[length];
        air = new float[length];
        splashGround = new float[length];
        splashAir = new float[length];
        mobileGround = new float[length];
        mobileAir = new float[length];
        routeGround = new float[length];
        routeAir = new float[length];
        value = new float[length];
        deaths = new float[length];
        coverGround = new float[length];
        coverAir = new float[length];
        prey = new float[length];
    }

    /** Сумма по клетке и восьми соседним. */
    public float around(float[] layer, int cx, int cy){
        float sum = 0f;
        for(int y = Math.max(0, cy - 1); y <= Math.min(height - 1, cy + 1); y++){
            for(int x = Math.max(0, cx - 1); x <= Math.min(width - 1, cx + 1); x++){
                sum += layer[x + y * width];
            }
        }
        return sum;
    }

    /** Самое большое значение в клетке и восьми соседних. */
    public float maxAround(float[] layer, int cx, int cy){
        float most = 0f;
        for(int y = Math.max(0, cy - 1); y <= Math.min(height - 1, cy + 1); y++){
            for(int x = Math.max(0, cx - 1); x <= Math.min(width - 1, cx + 1); x++){
                most = Math.max(most, layer[x + y * width]);
            }
        }
        return most;
    }

    /** Там, где mask > 0, сглаженный слой бросает память и равен нынешнему. */
    public static void settle(float[] smooth, float[] raw, float[] mask){
        for(int i = 0; i < smooth.length; i++){
            if(mask[i] > 0f) smooth[i] = raw[i];
        }
    }

    public int cellX(float worldX){
        return cellOf(worldX, width);
    }

    public int cellY(float worldY){
        return cellOf(worldY, height);
    }

    /** Номер клетки по мировой координате на любой оси, прижатый к краям сетки из count клеток. */
    public static int cellOf(float world, int count){
        return clamp(floor((world + offset) / cellSize), 0, count - 1);
    }

    public int index(float worldX, float worldY){
        return cellX(worldX) + cellY(worldY) * width;
    }

    /** Мировая координата центра клетки по любой оси. */
    public static float center(int cell){
        return cell * cellSize + cellSize / 2f - offset;
    }

    public float sample(float[] layer, float worldX, float worldY){
        return layer[index(worldX, worldY)];
    }

    /**
     * Прибавляет amount всем клеткам, чей центр попал в кольцо [minRadius, radius].
     * minRadius > 0 - мёртвая зона артиллерии. Без мёртвой зоны своя клетка получает значение всегда,
     * даже если радиус меньше расстояния до её центра.
     */
    public void addDisc(float[] layer, float x, float y, float radius, float minRadius, float amount){
        disc(layer, x, y, radius, minRadius, amount, false);
    }

    /** То же кольцо, но значения не складываются, а берётся наибольшее. */
    public void maxDisc(float[] layer, float x, float y, float radius, float minRadius, float value){
        disc(layer, x, y, radius, minRadius, value, true);
    }

    private void disc(float[] layer, float x, float y, float radius, float minRadius, float amount, boolean largest){
        if(radius < 0f) return;
        int x0 = Math.max(0, floor((x - radius + offset) / cellSize));
        int x1 = Math.min(width - 1, floor((x + radius + offset) / cellSize));
        int y0 = Math.max(0, floor((y - radius + offset) / cellSize));
        int y1 = Math.min(height - 1, floor((y + radius + offset) / cellSize));

        int ownX = floor((x + offset) / cellSize), ownY = floor((y + offset) / cellSize);
        float max2 = radius * radius, min2 = minRadius > 0f ? minRadius * minRadius : -1f;

        for(int cy = y0; cy <= y1; cy++){
            float dy = center(cy) - y;
            for(int cx = x0; cx <= x1; cx++){
                float dx = center(cx) - x;
                float d2 = dx * dx + dy * dy;
                boolean inside = d2 <= max2 && d2 >= min2;
                if(inside || (min2 < 0f && cx == ownX && cy == ownY)){
                    int at = cx + cy * width;
                    layer[at] = largest ? Math.max(layer[at], amount) : layer[at] + amount;
                }
            }
        }
    }

    public static void clear(float[] layer){
        Arrays.fill(layer, 0f);
    }

    /** Умножает слой на factor; совсем мелкие хвосты обнуляет, чтобы клетка не «помнила» вечно. */
    public static void decay(float[] layer, float factor){
        for(int i = 0; i < layer.length; i++){
            float v = layer[i];
            if(v == 0f) continue;
            v *= factor;
            layer[i] = v < 0.05f ? 0f : v;
        }
    }

    /** Подтягивает smooth к raw: вверх сразу, вниз - умножением на keep за вызов. */
    public static void follow(float[] smooth, float[] raw, float keep){
        for(int i = 0; i < smooth.length; i++){
            float faded = smooth[i] * keep;
            if(faded < 1f) faded = 0f;
            smooth[i] = Math.max(raw[i], faded);
        }
    }

    public static float max(float[] layer){
        float m = 0f;
        for(float v : layer){
            if(v > m) m = v;
        }
        return m;
    }

    private static int floor(float v){
        return (int)Math.floor(v);
    }

    private static int clamp(int v, int min, int max){
        return v < min ? min : v > max ? max : v;
    }
}
