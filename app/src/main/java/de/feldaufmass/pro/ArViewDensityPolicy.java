package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Optional persistent viewpoint metadata deduplication. No landmark,
 * photo, pose acceptance threshold or historical view is changed. */
final class ArViewDensityPolicy {
    private static final int DENSE=12;
    private static final double DOT=Math.cos(Math.toRadians(10));
    private final HashMap<String,List<float[]>> cells=new HashMap<>();
    private static String key(float[] p){
        if(p==null||p.length!=7)return null;
        for(float x:p)if(!Float.isFinite(x))return null;
        return (long)Math.floor(p[0]/.25)+":"+(long)Math.floor(p[1]/.25)+":"+(long)Math.floor(p[2]/.25);
    }
    void remember(float[] pose){
        String key=key(pose);if(key==null)return;
        // The existing snapshot owns the poses; do not duplicate arrays.
        cells.computeIfAbsent(key,k->new ArrayList<>()).add(pose);
    }
    boolean redundant(float[] candidate){
        String key=key(candidate);if(key==null)return false;
        List<float[]> local=cells.get(key);
        if(local==null||local.size()<DENSE)return false;
        for(float[] p:local){
            double x=(double)p[0]-candidate[0],y=(double)p[1]-candidate[1],z=(double)p[2]-candidate[2];
            if(x*x+y*y+z*z>.0625)continue;
            double dot=0,a=0,b=0;
            for(int i=3;i<7;i++){
                dot+=(double)p[i]*candidate[i];a+=(double)p[i]*p[i];b+=(double)candidate[i]*candidate[i];
            }
            if(a>0&&b>0&&Math.abs(dot)/Math.sqrt(a*b)>=DOT)return true;
        }
        return false;
    }
}
