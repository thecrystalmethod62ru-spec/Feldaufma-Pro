package de.feldaufmass.pro;

/** Foreground-only grace period for a paused workspace anchor.
 * Never treats a stale anchor pose as a verified position. */
final class ArPausedAnchorRecovery {
    static final long GRACE_MS=5000;
    private long since=-1;
    void reset(){since=-1;}
    boolean observe(long now,boolean eligible){
        if(!eligible||now<0){reset();return false;}
        if(since<0||now<since){since=now;return false;}
        if(now-since<GRACE_MS)return false;
        // Bound retries if no saved map exists or saving the draft fails.
        since=now;return true;
    }
}
