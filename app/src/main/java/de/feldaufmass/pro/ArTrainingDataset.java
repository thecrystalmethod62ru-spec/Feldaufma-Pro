package de.feldaufmass.pro;

import java.util.UUID;

/** Cumulative, project-local aggregate for opt-in developer training export.
 * No observations, photos, map points, location, project name or device IDs.
 * A random export series ID permits replacing overlapping cumulative snapshots. */
final class ArTrainingDataset {
    static final int SCHEMA=1;
    private static final long LIMIT=1_000_000_000L;
    private final String series;
    private final long[][][] counts=new long[2][ArLearningHistory.Method.values().length][ArLearningHistory.Outcome.values().length];
    private final long[][] millis=new long[2][ArLearningHistory.Method.values().length];
    ArTrainingDataset(){this(UUID.randomUUID().toString());}
    private ArTrainingDataset(String series){this.series=UUID.fromString(series).toString();}
    synchronized void record(ArLearningHistory.Method method,ArLearningHistory.Outcome outcome,long elapsed,boolean provisional){
        if(method==null||outcome==null||elapsed<0)throw new IllegalArgumentException("Ungültiges Trainingsergebnis");
        int p=provisional?1:0,m=method.ordinal(),o=outcome.ordinal();
        if(counts[p][m][o]>=LIMIT)return;
        counts[p][m][o]++;millis[p][m]+=Math.min(elapsed,60000);
    }
    synchronized long total(){
        long n=0;for(long[][] p:counts)for(long[] m:p)for(long c:m)n+=c;return n;
    }
    synchronized String encode(){
        StringBuilder b=new StringBuilder("1;").append(series);
        for(int p=0;p<2;p++)for(int m=0;m<counts[p].length;m++){
            b.append(';').append(millis[p][m]);for(long c:counts[p][m])b.append(',').append(c);
        }
        return b.toString();
    }
    static ArTrainingDataset decode(String raw){
        if(raw==null||raw.length()>8192)return new ArTrainingDataset();
        try{
            String[] rows=raw.split(";",-1);
            if(rows.length!=2+2*ArLearningHistory.Method.values().length||!"1".equals(rows[0]))throw new IllegalArgumentException();
            ArTrainingDataset a=new ArTrainingDataset(rows[1]);int i=2;
            for(int p=0;p<2;p++)for(int m=0;m<a.counts[p].length;m++){
                String[] row=rows[i++].split(",",-1);
                if(row.length!=1+a.counts[p][m].length)throw new IllegalArgumentException();
                long n=0;
                for(int o=0;o<a.counts[p][m].length;o++){
                    long c=Long.parseLong(row[o+1]);if(c<0||c>LIMIT)throw new IllegalArgumentException();
                    a.counts[p][m][o]=c;n+=c;
                }
                long ms=Long.parseLong(row[0]);if(ms<0||ms>60000*n)throw new IllegalArgumentException();
                a.millis[p][m]=ms;
            }
            return a;
        }catch(RuntimeException e){return new ArTrainingDataset();}
    }
    /** Strict numeric and enum-only export; series is random, not a project ID.
     * Each export is cumulative and must replace earlier snapshots of its series. */
    synchronized String exportJson(){
        StringBuilder b=new StringBuilder("{\"schema\":1,\"series\":\"").append(series)
            .append("\",\"kind\":\"cumulative_visual_search_statistics\",\"absolute_accuracy_verified\":false,\"rows\":[");
        boolean first=true;
        for(int p=0;p<2;p++)for(ArLearningHistory.Method method:ArLearningHistory.Method.values()){
            int m=method.ordinal();long n=0;for(long c:counts[p][m])n+=c;
            if(n==0)continue;
            if(!first)b.append(',');first=false;
            b.append("{\"provisional\":").append(p==1).append(",\"method\":\"").append(method.name())
                .append("\",\"elapsed_ms_sum\":").append(millis[p][m]);
            for(ArLearningHistory.Outcome outcome:ArLearningHistory.Outcome.values())
                b.append(",\"").append(outcome.name().toLowerCase(java.util.Locale.ROOT)).append("\":").append(counts[p][m][outcome.ordinal()]);
            b.append('}');
        }
        return b.append("]}").toString();
    }
}
