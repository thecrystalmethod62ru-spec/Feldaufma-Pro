package de.feldaufmass.pro;

import java.util.HashSet;
import java.util.Set;

/** Recovery-local evidence only. A changed set is not proof of motion.
 * Never removes landmarks or changes the geometric confirmation gate. */
final class ArWitnessContinuity {
    private static final long MAX_GAP=5_000_000_000L;
    private static final double MAX_MOVE_SQ=.15*.15;
    private static final double MIN_DOT=Math.cos(Math.toRadians(10)/2);
    private Set<String> baseline;
    private float[] position,rotation;
    private long revision=-1,time=-1;
    private int changes;
    private static boolean valid(float[] a,int n){
        if(a==null||a.length!=n)return false;
        for(float v:a)if(!Float.isFinite(v))return false;
        return true;
    }
    private boolean sameView(float[] p,float[] q){
        double dx=(double)p[0]-position[0],dy=(double)p[1]-position[1],dz=(double)p[2]-position[2];
        if(dx*dx+dy*dy+dz*dz>MAX_MOVE_SQ)return false;
        double dot=0,aa=0,bb=0;
        for(int i=0;i<4;i++){dot+=(double)q[i]*rotation[i];aa+=(double)q[i]*q[i];bb+=(double)rotation[i]*rotation[i];}
        return aa>1e-12&&bb>1e-12&&Math.abs(dot)/Math.sqrt(aa*bb)>=MIN_DOT;
    }
    private void seed(long now,long rev,Set<String> cells,float[] p,float[] q){
        baseline=new HashSet<>(cells);position=p.clone();rotation=q.clone();
        revision=rev;time=now;changes=0;
    }
    boolean observe(long now,long rev,Set<String> cells,float[] p,float[] q){
        if(now<=0||cells==null||cells.size()<8||cells.size()>4500||!valid(p,3)||!valid(q,4)){
            reset();return false;
        }
        if(baseline==null||rev!=revision||now<=time||now-time>MAX_GAP||!sameView(p,q)){
            seed(now,rev,cells,p,q);return false;
        }
        time=now;
        int shared=0;for(String cell:cells)if(baseline.contains(cell))shared++;
        // Use the smaller set: a mere increase in visible landmarks is not turnover.
        if(2L*shared>=Math.min(cells.size(),baseline.size())){
            seed(now,rev,cells,p,q);return false;
        }
        if(++changes<2)return false;
        seed(now,rev,cells,p,q);return true;
    }
    void reset(){baseline=null;position=null;rotation=null;revision=-1;time=-1;changes=0;}
}
