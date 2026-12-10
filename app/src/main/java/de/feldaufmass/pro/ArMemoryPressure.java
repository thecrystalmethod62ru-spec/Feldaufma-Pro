package de.feldaufmass.pro;

/** Observed process heap pressure, not a diagnosis of a native leak. */
final class ArMemoryPressure {
    private static final long MIB=1024L*1024,COOLDOWN=30000;
    private long nativeFloor=-1,last=-1,trimAt=-1,requests;
    private int consecutive;
    synchronized boolean observe(long now,long used,long limit,long nativeBytes){
        if(now<0||now<=last||used<0||limit<=0||nativeBytes<0)return false;
        if(last>=0&&now-last>10000){consecutive=0;nativeFloor=-1;}
        last=now;
        if(nativeFloor<0||nativeBytes<nativeFloor)nativeFloor=nativeBytes;
        boolean high=used>=limit-limit/6||nativeBytes-nativeFloor>=64*MIB;
        consecutive=high?Math.min(3,consecutive+1):0;
        if(consecutive<3||(trimAt>=0&&now-trimAt<COOLDOWN))return false;
        trimAt=now;requests++;consecutive=0;nativeFloor=nativeBytes;return true;
    }
    synchronized boolean recentPressure(long now){return trimAt>=0&&now>=trimAt&&now-trimAt<COOLDOWN;}
    synchronized String report(){return "Diagnostic AI · Speicherentlastung: "+requests+" Anforderungen (kein Lecknachweis)";}
}
