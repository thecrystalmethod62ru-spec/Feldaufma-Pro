package de.feldaufmass.pro;

/** Bounded detector exploration on later frames, never a second extraction
 * of the same frame and never a relaxation of geometric confirmation. */
final class ArDetectorRetryPolicy {
    private static final long MAX_GAP_NS=10_000_000_000L;
    private static final long COOLDOWN_NS=4_000_000_000L, UNPRODUCTIVE_COOLDOWN_NS=12_000_000_000L;
    private int misses,unproductiveTrials;
    private long last=-1,trialAt=-1;
    private boolean trial;
    int threshold(long timestamp){
        if(timestamp<=0||last>=0&&(timestamp<=last||timestamp-last>MAX_GAP_NS)){
            reset();return 0;
        }
        trial=misses>=2&&(trialAt<0||timestamp-trialAt>=(unproductiveTrials>=2?UNPRODUCTIVE_COOLDOWN_NS:COOLDOWN_NS));
        if(trial){trialAt=timestamp;misses=0;}
        last=timestamp;
        return trial?6:0;
    }
    void observe(ArRecoveryStrategy.Cause cause,String hint,boolean candidate){
        boolean usableImage=hint==null||hint.isEmpty();
        if(candidate){misses=0;unproductiveTrials=0;return;}
        if(trial&&usableImage&&(cause==ArRecoveryStrategy.Cause.TOO_FEW_FEATURES
                ||cause==ArRecoveryStrategy.Cause.TOO_FEW_MATCHES||cause==ArRecoveryStrategy.Cause.GEOMETRY_REJECTED
                ||cause==ArRecoveryStrategy.Cause.CLUSTERED)){
            unproductiveTrials=Math.min(2,unproductiveTrials+1);
        }
        if(!usableImage||cause!=ArRecoveryStrategy.Cause.TOO_FEW_FEATURES&&cause!=ArRecoveryStrategy.Cause.TOO_FEW_MATCHES){
            misses=0;return;
        }
        if(!trial)misses=Math.min(2,misses+1);
    }
    void reset(){misses=0;unproductiveTrials=0;last=-1;trialAt=-1;trial=false;}
}
