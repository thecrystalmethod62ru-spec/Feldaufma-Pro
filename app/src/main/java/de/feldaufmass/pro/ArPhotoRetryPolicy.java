package de.feldaufmass.pro;

/** Briefly avoid repeating a conclusive unsuccessful appearance lookup on
 * virtually the same image. Never affects metric/global descriptor search. */
final class ArPhotoRetryPolicy {
    private static final long BACKOFF_MS=4000;
    private long missedAt=-1,revision=-1;
    private LocalReferencePhotoIndex.Signature missed;
    boolean allow(long now,long current,LocalReferencePhotoIndex.Signature query){
        return missed==null||revision!=current||now<missedAt||now-missedAt>=BACKOFF_MS
                ||query==null||!query.usable()||missed.distance(query)>6;
    }
    void observe(long now,long current,LocalReferencePhotoIndex.Signature query,
                 LocalReferencePhotoIndex.Status status){
        if(status==LocalReferencePhotoIndex.Status.NO_MATCH||status==LocalReferencePhotoIndex.Status.AMBIGUOUS){
            if(query!=null&&query.usable()){missed=query;missedAt=now;revision=current;}
        }else reset(); // Incomplete indexing must continue; do not cache misses.
    }
    void reset(){missed=null;missedAt=-1;revision=-1;}
}
