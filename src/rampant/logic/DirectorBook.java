package rampant.logic;

/**
 * Всё, что директор помнит об этой партии: настроение, очки команд и выученные цены. Записывается в строку,
 * чтобы переживать сохранение вместе с картой. Чистая Java.
 */
public final class DirectorBook{
    private static final int teams = 256;
    private static final String version = "1";

    public Mood mood = Mood.attack;
    public int wavesLeft = DirectorRules.firstWaves;
    private final float[] learned = new float[Maneuver.values().length];
    private final float[] points = new float[teams];
    private final boolean[] known = new boolean[teams];

    public DirectorBook(){
        for(int i = 0; i < learned.length; i++) learned[i] = 1f;
    }

    public float points(int team){
        return known[team] ? points[team] : DirectorRules.startPoints;
    }

    public void setPoints(int team, float value){
        known[team] = true;
        points[team] = value > 0f ? Math.min(value, DirectorRules.maxPoints) : 0f;
    }

    public void gain(int team, float amount){
        setPoints(team, points(team) + amount);
    }

    public float learned(Maneuver maneuver){
        return learned[maneuver.ordinal()];
    }

    public void setLearned(Maneuver maneuver, float factor){
        learned[maneuver.ordinal()] = DirectorRules.clampFactor(factor);
    }

    public String encode(){
        StringBuilder out = new StringBuilder(version);
        out.append('|').append(mood.name()).append('|').append(wavesLeft).append('|');
        for(int i = 0; i < learned.length; i++){
            if(i > 0) out.append(',');
            out.append(learned[i]);
        }
        out.append('|');
        boolean first = true;
        for(int team = 0; team < teams; team++){
            if(!known[team]) continue;
            if(!first) out.append(',');
            first = false;
            out.append(team).append(':').append(points[team]);
        }
        return out.toString();
    }

    /** Пустая или испорченная запись - просто чистый лист: из-за неё партия не должна падать. */
    public static DirectorBook decode(String text){
        DirectorBook book = new DirectorBook();
        if(text == null || text.isEmpty()) return book;
        try{
            //-1: без него пустые куски в конце пропали бы, и запись без очков казалась бы обрезанной
            String[] parts = text.split("\\|", -1);
            if(parts.length != 5 || !parts[0].equals(version)) return book;
            book.mood = Mood.valueOf(parts[1]);
            book.wavesLeft = Math.max(1, Integer.parseInt(parts[2]));
            String[] factors = parts[3].split(",");
            for(int i = 0; i < factors.length && i < book.learned.length; i++){
                book.setLearned(Maneuver.values()[i], Float.parseFloat(factors[i]));
            }
            if(!parts[4].isEmpty()){
                for(String pair : parts[4].split(",")){
                    int colon = pair.indexOf(':');
                    int team = Integer.parseInt(pair.substring(0, colon));
                    if(team >= 0 && team < teams) book.setPoints(team, Float.parseFloat(pair.substring(colon + 1)));
                }
            }
            return book;
        }catch(RuntimeException broken){
            return new DirectorBook();
        }
    }
}
