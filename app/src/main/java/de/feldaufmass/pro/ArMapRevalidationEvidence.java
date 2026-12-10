package de.feldaufmass.pro;

import java.util.ArrayDeque;

/** Short-lived camera-space evidence. Never persist unverified coordinates
 * or infer a moved object from a missing descriptor. */
final class ArMapRevalidationEvidence {
    private static final long AGE_NS=10_000_000_000L;
    private static final int CAPACITY=16;
    private static final class Sample {
        final long time; final float[] center;
        Sample(long time,float[] center){this.time=time;this.center=center.clone();}
    }
    private final ArrayDeque<Sample> samples=new ArrayDeque<>();
    private long revision=-1,lastTime=-1;
    synchronized void clear(){samples.clear();revision=lastTime=-1;}
    private static boolean valid(float[] p){
        return p!=null&&p.length==3&&Float.isFinite(p[0])&&Float.isFinite(p[1])&&Float.isFinite(p[2]);
    }
    private static double distance(float[] a,float[] b){
        double x=(double)a[0]-b[0],y=(double)a[1]-b[1],z=(double)a[2]-b[2];return x*x+y*y+z*z;
    }
    synchronized void observe(long time,long revision,float[] camera,boolean missing,
            ArRecoveryStrategy.Cause cause,String hint,int features,boolean clustered,boolean fast){
        if(time<=0||revision<0||!valid(camera))return;
        if(this.revision!=revision){clear();this.revision=revision;}
        if(time<=lastTime)return;
        lastTime=time;
        while(!samples.isEmpty()&&time-samples.peekFirst().time>AGE_NS)samples.removeFirst();
        if(!missing||cause!=ArRecoveryStrategy.Cause.TOO_FEW_MATCHES||hint==null||!hint.isEmpty()
                ||features<80||clustered||fast)return;
        if(samples.size()==CAPACITY)samples.removeFirst();
        samples.addLast(new Sample(time,camera));
    }
    synchronized boolean needsRecheck(long time,long revision,float[] confirmedCamera){
        if(this.revision!=revision||time<lastTime||!valid(confirmedCamera))return false;
        int count=0;float[] first=null;boolean different=false;
        for(Sample s:samples){
            if(time<s.time||time-s.time>AGE_NS||distance(s.center,confirmedCamera)>2.25)continue;
            count++;
            if(first==null)first=s.center;
            else if(distance(first,s.center)>=.09)different=true;
        }
        return count>=3&&different;
    }
}
