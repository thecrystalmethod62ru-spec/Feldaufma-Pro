package de.feldaufmass.pro;

/** Bounded detector exploration on later frames, never a second extraction
 * of the same frame and never a relaxation of geometric confirmation. */
final class ArDetectorRetryPolicy {
    private static final long MAX_GAP_NS=10_000_000_000L;
    private static final long COOLDOWN_NS=4_000_000_000L;
    private int misses;
    private long last=-1,trialAt=-1;
    private boolean trial;
    int threshold(long timestamp){
        if(timestamp<=0||last>=0&&(timestamp<=last||timestamp-last>MAX_GAP_NS)){
            reset();return 0;
        }
        trial=misses>=2&&(trialAt<0||timestamp-trialAt>=COOLDOWN_NS);
        if(trial){trialAt=timestamp;misses=0;}
        last=timestamp;
        return trial?6:0;
    }
    void observe(ArRecoveryStrategy.Cause cause,String hint,boolean candidate){
        if(candidate||hint!=null&&!hint.isEmpty()||
                cause!=ArRecoveryStrategy.Cause.TOO_FEW_FEATURES&&cause!=ArRecoveryStrategy.Cause.TOO_FEW_MATCHES){
            misses=0;return;
        }
        if(!trial)misses=Math.min(2,misses+1);
    }
    void reset(){misses=0;last=-1;trialAt=-1;trial=false;}
}
