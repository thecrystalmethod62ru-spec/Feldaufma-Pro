package de.feldaufmass.pro;

/** Worker-local experience for optional local expansion. Global verification
 * and the metric gate remain unchanged. Candidate yield is not ground truth. */
final class ArExpansionLearning {
    private static final long MAX_AGE_MS=15000;
    private static final double MAX_SHIFT_SQUARED=4.0;
    private long revision=-1,last=-1;
    private double[] center;
    private int missesWithGlobalCandidate;
    private static boolean valid(double[] p){
        if(p==null||p.length!=3)return false;
        for(double v:p)if(!Double.isFinite(v))return false;
        return true;
    }
    private boolean sameScope(long now,long rev,double[] p){
        if(center==null||!valid(p)||rev!=revision||now<last||now-last>MAX_AGE_MS)return false;
        double dx=p[0]-center[0],dy=p[1]-center[1],dz=p[2]-center[2];
        return dx*dx+dy*dy+dz*dz<=MAX_SHIFT_SQUARED;
    }
    /** Skip only one optional expansion after three relevant misses;
     * fresh attempts then resume. No suppression of ordinary local/global. */
    boolean skipOnce(long now,long rev,double[] p){
        if(!sameScope(now,rev,p)){reset();return false;}
        if(missesWithGlobalCandidate<3)return false;
        reset();return true;
    }
    void observe(long now,long rev,double[] p,boolean expandedCandidate,boolean globalCandidate){
        if(now<0||!valid(p)||expandedCandidate||!globalCandidate){reset();return;}
        if(!sameScope(now,rev,p)){reset();center=p.clone();revision=rev;}
        last=now;missesWithGlobalCandidate=Math.min(3,missesWithGlobalCandidate+1);
    }
    void reset(){revision=-1;last=-1;center=null;missesWithGlobalCandidate=0;}
}
