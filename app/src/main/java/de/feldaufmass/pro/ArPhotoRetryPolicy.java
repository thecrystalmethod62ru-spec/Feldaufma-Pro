package de.feldaufmass.pro;

/** Briefly avoid repeating a conclusive unsuccessful appearance lookup on
 * virtually the same image and viewpoint. Never gates metric search. */
final class ArPhotoRetryPolicy {
    private static final long BACKOFF_MS=4000;
    private static final double MOVE_M=0.25, TURN_DOT=Math.cos(Math.toRadians(12)/2);
    private long missedAt=-1,revision=-1;
    private LocalReferencePhotoIndex.Signature missed;
    private float[] missedPosition,missedRotation;
    boolean allow(long now,long current,LocalReferencePhotoIndex.Signature query){
        return allow(now,current,query,null,null);
    }
    boolean allow(long now,long current,LocalReferencePhotoIndex.Signature query,float[] position,float[] rotation){
        return missed==null||revision!=current||now<missedAt||now-missedAt>=BACKOFF_MS
                ||query==null||!query.usable()||missed.distance(query)>6
                ||viewChanged(missedPosition,missedRotation,position,rotation);
    }
    private static boolean valid(float[] v,int n){
        if(v==null||v.length!=n)return false;
        for(float x:v)if(!Float.isFinite(x))return false;
        return true;
    }
    private static boolean viewChanged(float[] a,float[] q,float[] b,float[] r){
        if(valid(a,3)&&valid(b,3)){
            double dx=(double)a[0]-b[0],dy=(double)a[1]-b[1],dz=(double)a[2]-b[2];
            if(dx*dx+dy*dy+dz*dz>=MOVE_M*MOVE_M)return true;
        }
        if(valid(q,4)&&valid(r,4)){
            double dot=0,aa=0,bb=0;
            for(int i=0;i<4;i++){dot+=(double)q[i]*r[i];aa+=(double)q[i]*q[i];bb+=(double)r[i]*r[i];}
            if(aa>1e-12&&bb>1e-12&&Math.abs(dot)/Math.sqrt(aa*bb)<TURN_DOT)return true;
        }
        return false;
    }
    void observe(long now,long current,LocalReferencePhotoIndex.Signature query,
                 LocalReferencePhotoIndex.Status status){
        observe(now,current,query,status,null,null);
    }
    void observe(long now,long current,LocalReferencePhotoIndex.Signature query,
                 LocalReferencePhotoIndex.Status status,float[] position,float[] rotation){
        if(status==LocalReferencePhotoIndex.Status.NO_MATCH||status==LocalReferencePhotoIndex.Status.AMBIGUOUS){
            geometryRejected(now,current,query,position,rotation);
        }else reset(); // Incomplete indexing must continue; do not cache misses.
    }
    // A matched photo without independently sufficient geometry is also
    // unproductive for the same view. Do not retry until motion or expiry.
    void geometryRejected(long now,long current,LocalReferencePhotoIndex.Signature query,
                          float[] position,float[] rotation){
        if(query==null||!query.usable())return;
        missed=query;missedAt=now;revision=current;
        missedPosition=valid(position,3)?position.clone():null;
        missedRotation=valid(rotation,4)?rotation.clone():null;
    }
    void reset(){missed=null;missedAt=-1;revision=-1;missedPosition=null;missedRotation=null;}
}
