package de.feldaufmass.pro;

/** Experimental scheduler only. It cannot authorize or apply any pose.
 * A caller may run a shadow neural matcher on a detached frame only.
 * All inputs must describe the same completed ORB search and map revision.
 * Own one instance per recovery session on the existing worker thread.
 */
final class ArNeuralSearchPolicy {
    enum Decision { ORB_SUFFICIENT, UNAVAILABLE, INVALID_FRAME, RESOURCE_LIMIT,
        NEED_BETTER_VIEW, NEED_GLOBAL_ORB, NEED_MORE_EVIDENCE, COOLDOWN, SHADOW_TRIAL }
    static final long COOLDOWN_MS=5000L;
    static final long MAX_EVIDENCE_GAP_MS=10000L;
    private long lastFrame=-1,lastTime=-1,lastTrial=-1;
    private int misses;
    void reset(){lastFrame=-1;lastTime=-1;lastTrial=-1;misses=0;}

    Decision afterOrb(long frame,long now,ArRecoveryStrategy.Cause cause,
            boolean orbCandidate,boolean globalSearchComplete,boolean usableImage,
            boolean backendAvailable,boolean compatibleMap,boolean fresh,
            int thermalStatus,boolean batterySaver,boolean memorySafe){
        if(!fresh||frame<=0||now<0||frame<=lastFrame||now<lastTime){
            misses=0;
            return Decision.INVALID_FRAME;
        }
        if(lastTime>=0&&now-lastTime>MAX_EVIDENCE_GAP_MS)misses=0;
        lastFrame=frame;lastTime=now;
        if(orbCandidate){misses=0;return Decision.ORB_SUFFICIENT;}
        if(!backendAvailable||!compatibleMap){misses=0;return Decision.UNAVAILABLE;}
        // Unknown thermal state is not permission to start expensive work.
        if(thermalStatus<0||thermalStatus>=3||batterySaver||!memorySafe){
            misses=0;return Decision.RESOURCE_LIMIT;
        }
        if(!usableImage||(cause!=ArRecoveryStrategy.Cause.TOO_FEW_FEATURES
                &&cause!=ArRecoveryStrategy.Cause.TOO_FEW_MATCHES)){
            misses=0;return Decision.NEED_BETTER_VIEW;
        }
        if(!globalSearchComplete){misses=0;return Decision.NEED_GLOBAL_ORB;}
        misses=Math.min(2,misses+1);
        if(misses<2)return Decision.NEED_MORE_EVIDENCE;
        if(lastTrial>=0&&now-lastTrial<COOLDOWN_MS)return Decision.COOLDOWN;
        lastTrial=now;misses=0;
        return Decision.SHADOW_TRIAL;
    }
}
