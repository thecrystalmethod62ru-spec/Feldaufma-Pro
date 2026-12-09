package de.feldaufmass.pro;

/** Rolling reticle filter, independent of ARCore and rendering. Metres, nanoseconds. */
final class ArAimFilter {
    static final double SPREAD_M=.035, ACCEPTABLE_SPREAD_M=.07;
    private static final long WINDOW_NS=350_000_000L,MIN_SPAN_NS=150_000_000L;
    private static final int CAPACITY=32;
    private final java.util.ArrayDeque<Sample> samples=new java.util.ArrayDeque<>();
    private final double[] xs=new double[CAPACITY],ys=new double[CAPACITY],zs=new double[CAPACITY];
    private boolean computed;
    private ArMeasure.Point cached, cachedAcceptable;
    private boolean acceptableComputed;
    private static final class Sample {
        final long time; final ArMeasure.Point point;
        Sample(long time,ArMeasure.Point point){this.time=time;this.point=point;}
    }
    void clear(){samples.clear();computed=false;cached=null;acceptableComputed=false;cachedAcceptable=null;}
    boolean isEmpty(){return samples.isEmpty();}
    boolean ready(){return samples.size()>=4&&samples.getLast().time-samples.getFirst().time>=MIN_SPAN_NS;}
    void add(long now,ArMeasure.Point point){
        if(now<=0||point==null||!Double.isFinite(point.x)||!Double.isFinite(point.y)||!Double.isFinite(point.z)){clear();return;}
        if(!samples.isEmpty()){
            long previous=samples.getLast().time;
            if(now==previous){
                // Duplicate rendering cannot contribute a new observation.
                // A contradictory hit in the same frame invalidates readiness.
                if(!matches(point,samples.getLast().point))clear();
                return;
            }
            if(now<previous||now-previous>WINDOW_NS)clear();
        }
        samples.addLast(new Sample(now,point));
        while(now-samples.getFirst().time>WINDOW_NS)samples.removeFirst();
        while(samples.size()>CAPACITY)samples.removeFirst();
        computed=false;cached=null;acceptableComputed=false;cachedAcceptable=null;
    }
    ArMeasure.Point stable(){
        if(!ready())return null;
        if(computed)return cached;
        computed=true;
        cached=estimate(SPREAD_M);
        return cached;
    }
    /** A separate, explicitly lower-quality target; never used for reference capture. */
    ArMeasure.Point acceptable(){
        ArMeasure.Point strict=stable();
        if(strict!=null)return strict;
        if(!ready())return null;
        if(!acceptableComputed){acceptableComputed=true;cachedAcceptable=estimate(ACCEPTABLE_SPREAD_M);}
        return cachedAcceptable;
    }
    private ArMeasure.Point estimate(double tolerance){
        int n=samples.size(),i=0;
        for(Sample s:samples){xs[i]=s.point.x;ys[i]=s.point.y;zs[i]=s.point.z;i++;}
        java.util.Arrays.sort(xs,0,n);java.util.Arrays.sort(ys,0,n);java.util.Arrays.sort(zs,0,n);
        double x=(xs[(n-1)/2]+xs[n/2])/2,y=(ys[(n-1)/2]+ys[n/2])/2,z=(zs[(n-1)/2]+zs[n/2])/2;
        double sx=0,sy=0,sz=0;int accepted=0;
        long firstAccepted=0,lastAccepted=0;
        for(Sample s:samples){
            if(!within(s.point,x,y,z,tolerance))continue;
            if(accepted==0)firstAccepted=s.time;
            lastAccepted=s.time;
            sx+=s.point.x;sy+=s.point.y;sz+=s.point.z;accepted++;
        }
        // Only mutually consistent observations may establish the dwell time.
        if(accepted<4||accepted*5<n*4||lastAccepted-firstAccepted<MIN_SPAN_NS
                ||!within(samples.getLast().point,x,y,z,tolerance))return null;
        ArMeasure.Point candidate=new ArMeasure.Point(sx/accepted,sy/accepted,sz/accepted);
        // The actual returned target, not just the median, must agree with the latest hit.
        if(!matches(samples.getLast().point,candidate,tolerance))return null;
        return candidate;
    }
    static boolean matches(ArMeasure.Point p,ArMeasure.Point target){
        return matches(p,target,SPREAD_M);
    }
    static boolean matches(ArMeasure.Point p,ArMeasure.Point target,double tolerance){
        return p!=null&&target!=null&&within(p,target.x,target.y,target.z,tolerance);
    }
    private static boolean within(ArMeasure.Point p,double x,double y,double z,double tolerance){
        double dx=p.x-x,dy=p.y-y,dz=p.z-z;
        return dx*dx+dy*dy+dz*dz<=tolerance*tolerance;
    }
}
