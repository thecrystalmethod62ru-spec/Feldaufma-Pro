package de.feldaufmass.pro;

import com.google.ar.core.Pose;

/** Holds the confirmed OpenCV workspace through transient ARCore anchor changes.
 * This is a temporal check, not another independent visual registration. */
final class ArWorkspacePoseGate {
    private static final double STEP_M=.02, STEP_RAD=Math.toRadians(.10);
    private static final double AGREEMENT_M=.008, AGREEMENT_RAD=Math.toRadians(.04);
    private static final long MIN_NS=200_000_000L, MAX_GAP_NS=150_000_000L;
    private static final int MIN_FRAMES=5;
    private Pose accepted, confirmedBaseline, candidate;
    private long timestamp=-1, started=-1;
    private int frames, detected, rejected, confirmed;
    private double maxMetres,maxRadians;
    private boolean pending, recheckRequired;
    void seed(Pose pose){clear();accepted=pose;confirmedBaseline=pose;}
    void clear(){accepted=null;confirmedBaseline=null;candidate=null;timestamp=-1;started=-1;frames=0;pending=false;recheckRequired=false;}
    void interrupt(){candidate=null;frames=0;started=-1;}
    boolean pending(){return pending;}
    boolean recheckRequired(){return recheckRequired;}
    Pose observe(long time,Pose raw){
        if(time<=0||time<=timestamp)return accepted;
        if(timestamp>=0&&time-timestamp>MAX_GAP_NS)interrupt();
        timestamp=time;
        if(accepted==null||!valid(raw)){interrupt();if(accepted!=null)pending=true;return accepted;}
        double metres=distance(accepted,raw), radians=angle(accepted,raw);
        // Compare with the last confirmed baseline as well: small consecutive
        // changes must not bypass the jump gate by accumulating frame by frame.
        double baselineMetres=distance(confirmedBaseline,raw), baselineRadians=angle(confirmedBaseline,raw);
        if(metres<=STEP_M&&radians<=STEP_RAD&&baselineMetres<=STEP_M&&baselineRadians<=STEP_RAD){
            if(pending)rejected++;
            pending=false;recheckRequired=false;interrupt();accepted=raw;return accepted;
        }
        maxMetres=Math.max(maxMetres,Math.max(metres,baselineMetres));maxRadians=Math.max(maxRadians,Math.max(radians,baselineRadians));
        if(!pending){detected++;pending=true;}
        if(candidate==null||distance(candidate,raw)>AGREEMENT_M||angle(candidate,raw)>AGREEMENT_RAD){
            candidate=raw;frames=1;started=time;return accepted;
        }
        frames++;
        if(frames>=MIN_FRAMES&&time-started>=MIN_NS){
            // Temporal agreement is not a metric validation. Hold the last
            // trusted transform until OpenCV independently registers again.
            if(!recheckRequired)confirmed++;
            recheckRequired=true;
        }
        return accepted;
    }
    String report(){return String.format(java.util.Locale.GERMANY,
        "OpenCV · Ankersprung: %d erkannt · %d zurückgekehrt · %d stabil, OpenCV-Prüfung nötig · max. %.2f cm / %.3f° · %s",
        detected,rejected,confirmed,maxMetres*100,Math.toDegrees(maxRadians),recheckRequired?"OpenCV-Neuregistrierung nötig":pending?"Prüfung läuft":"keine offene Prüfung");}
    private static boolean valid(Pose p){
        if(p==null)return false;
        for(float v:p.getTranslation())if(!Float.isFinite(v))return false;
        double n=0;
        for(float v:p.getRotationQuaternion()){if(!Float.isFinite(v))return false;n+=(double)v*v;}
        return Math.abs(n-1)<.01;
    }
    private static double distance(Pose a,Pose b){
        return Math.hypot(Math.hypot((double)a.tx()-b.tx(),(double)a.ty()-b.ty()),(double)a.tz()-b.tz());
    }
    private static double angle(Pose a,Pose b){
        float[] x=a.getRotationQuaternion(),y=b.getRotationQuaternion();
        double dot=0,xx=0,yy=0;
        for(int i=0;i<4;i++){dot+=(double)x[i]*y[i];xx+=(double)x[i]*x[i];yy+=(double)y[i]*y[i];}
        return 2*Math.acos(Math.min(1,Math.abs(dot)/Math.sqrt(xx*yy)));
    }
}
