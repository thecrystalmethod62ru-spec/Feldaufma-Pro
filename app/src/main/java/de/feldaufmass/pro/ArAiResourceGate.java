package de.feldaufmass.pro;

/** Initial conservative development thresholds, not a measured device guarantee. */
final class ArAiResourceGate {
    enum Decision { ALLOW, UNKNOWN, LOW_FPS, THERMAL, LOW_MEMORY, JAVA_HEAP, POWER_SAVER }
    /** Immediate shedding, delayed re-admission. Observations must span three seconds. */
    static final class Recovery {
        private long blockedAt=-1, healthySince=-1, lastAt=-1;
        synchronized boolean allow(Decision decision,long now){
            if(now<0||now<lastAt){blockedAt=Math.max(0,now);healthySince=-1;lastAt=now;return false;}
            lastAt=now;
            if(decision!=Decision.ALLOW){blockedAt=now;healthySince=-1;return false;}
            if(blockedAt<0)return true;
            if(healthySince<0)healthySince=now;
            if(now-healthySince<3000)return false;
            blockedAt=-1;healthySince=-1;return true;
        }
    }
    static Decision evaluate(double fps,long sampleAgeMs,int thermal,boolean saver,
                             boolean lowMemory,long available,long threshold,long used,long limit){
        if(!Double.isFinite(fps)||fps<=0||sampleAgeMs<0||sampleAgeMs>5000||thermal<0||
           available<0||threshold<0||used<0||limit<=0)return Decision.UNKNOWN;
        if(thermal>=3)return Decision.THERMAL;
        if(lowMemory||available<=Math.max(threshold,256L*1024*1024))return Decision.LOW_MEMORY;
        if(used>=limit*.85)return Decision.JAVA_HEAP;
        if(saver)return Decision.POWER_SAVER;
        if(fps<24)return Decision.LOW_FPS;
        return Decision.ALLOW;
    }
}
