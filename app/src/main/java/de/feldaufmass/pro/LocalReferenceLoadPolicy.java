package de.feldaufmass.pro;

/** Schedules optional visual-reference work, never changes geometric gates.
 * Thermal values follow PowerManager.THERMAL_STATUS_* (0..6).
 * These are OS severity levels, not measured temperatures in degrees. */
final class LocalReferenceLoadPolicy {
    private static final long COOL_DOWN_MS=20000;
    private int thermal,lowerCandidate=-1;
    private long lowerSince,lastThermalSample=-1;
    private static final long MAX_SAMPLE_GAP_MS=6000;
    private boolean powerSave;
    // Runtime pressure is separate from thermal/FPS measurements. Only
    // optional search acceleration is affected, never the baseline cadence.
    private static final long SEARCH_PRESSURE_AGE_MS=30000;
    private static final long SLOW_SEARCH_MS=300;
    private int searchPressure;
    private boolean searchBackoff;
    private long lastSearchObservation=-1;
    private boolean freshSearchPressure(long now){
        return lastSearchObservation>=0&&now>=lastSearchObservation
                &&now-lastSearchObservation<=SEARCH_PRESSURE_AGE_MS;
    }
    void observeSearch(long now,long elapsedMs,boolean freshFrame){
        if(now<0||elapsedMs<0)return;
        if(!freshSearchPressure(now)){searchPressure=0;searchBackoff=false;}
        lastSearchObservation=now;
        if(!freshFrame)searchPressure=Math.min(6,searchPressure+2);
        else if(elapsedMs>=SLOW_SEARCH_MS)searchPressure=Math.min(6,searchPressure+1);
        else searchPressure=Math.max(0,searchPressure-1);
        if(searchPressure>=3)searchBackoff=true;
        else if(searchPressure==0)searchBackoff=false;
    }
    boolean allowAdaptiveSearch(double fps,long now){
        return allowReferenceReinforcement(fps)&&!(freshSearchPressure(now)&&searchBackoff);
    }
    String searchPressureReport(long now){
        return "Spatial AI · Suchlast: "+(freshSearchPressure(now)?searchPressure:0)
                +"/6 · Zusatzbeschleunigung "+(freshSearchPressure(now)&&searchBackoff?"pausiert":"nicht durch Suchlast blockiert");
    }
    void update(int reported,boolean saver,long now){
        powerSave=saver;
        // A sleeping phone or an unavailable sensor does not prove cooling.
        // Samples normally arrive every 2 seconds; restart the lower-severity
        // window after a long gap, even if the next reading looks cool.
        if(now<0||(lastThermalSample>=0&&now<lastThermalSample)){
            lowerCandidate=-1;lastThermalSample=-1;return;
        }
        if(lastThermalSample>=0&&now-lastThermalSample>MAX_SAMPLE_GAP_MS)lowerCandidate=-1;
        lastThermalSample=now;
        if(reported<0||reported>6){lowerCandidate=-1;return;}
        if(reported>=thermal){
            thermal=reported;lowerCandidate=-1;return;
        }
        if(lowerCandidate!=reported){lowerCandidate=reported;lowerSince=now;return;}
        if(now-lowerSince>=COOL_DOWN_MS){thermal=reported;lowerCandidate=-1;}
    }
    boolean paused(){return thermal>=4;}
    long captureInterval(double fps){
        long base=!Double.isFinite(fps)||fps<18?1500:fps<24?750:350;
        if(powerSave)base=Math.max(base,1000);
        if(thermal==2)base=Math.max(base,1500);
        if(thermal>=3)base=Math.max(base,4000);
        return base;
    }
    long recoveryInterval(double fps,long elapsedMs){
        // Foreground recovery is latency-sensitive; capture/checkpoint cadence
        // is unchanged. Keep one worker in flight and all thermal guards.
        long interval=thermal==0&&!powerSave&&Double.isFinite(fps)&&fps>=28?150:captureInterval(fps);
        long base=Math.max(interval,Math.min(2500,Math.max(0,elapsedMs)/3));
        if(thermal>=3)base=Math.max(base,5000);
        return base;
    }
    // After a usable observation, the submit-time deadline already includes the
    // worker's runtime. Preserve a quiet interval of at least twice its cost.
    long nextRecoveryAttempt(long now,long submitDeadline,double fps,long elapsedMs,
                             boolean candidate,boolean prolonged){
        long interval=recoveryInterval(fps,elapsedMs);
        if(prolonged)return now+Math.max(2500,interval);
        if(!candidate||thermal!=0||powerSave||!Double.isFinite(fps)||fps<28
                ||elapsedMs<0||elapsedMs>=interval/2)return now+interval;
        return Math.max(submitDeadline,now+Math.max(80,2*elapsedMs));
    }
    boolean allowBackgroundCheck(double fps){return thermal<=1&&!powerSave&&Double.isFinite(fps)&&fps>=28;}
    boolean allowReferenceReinforcement(double fps){return thermal==0&&!powerSave&&Double.isFinite(fps)&&fps>=28;}
    long backgroundCheckInterval(boolean advised){return advised?1500:5000;}
    boolean allowSurfaceFallback(){return thermal<4;}
    String warning(){
        if(paused())return "Gerät zu heiß · OpenCV pausiert";
        if(thermal>=3)return "Thermische Belastung · OpenCV stark gedrosselt";
        if(thermal>=2)return "Thermische Belastung · OpenCV gedrosselt";
        if(powerSave)return "Energiesparmodus · OpenCV gedrosselt";
        return "";
    }
}
