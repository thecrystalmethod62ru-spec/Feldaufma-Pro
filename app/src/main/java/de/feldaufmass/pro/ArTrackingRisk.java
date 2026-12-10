package de.feldaufmass.pro;

/** Early warning only. No risk signal may confirm a pose or move a route. */
final class ArTrackingRisk {
    enum Level {
        NONE(""), MOTION("Kamera langsamer bewegen – Tracking-Risiko"),
        DISTANCE("Feste Orientierungspunkte in Ankernähe anvisieren"),
        WEAK_EVIDENCE("OpenCV-Kontrolle ohne Treffer – feste Struktur anvisieren"),
        DRIFT("Positionsabweichung möglich – unabhängige Prüfung läuft");
        final String hint; Level(String hint){this.hint=hint;}
    }
    private final ArAccuracyProfile accuracy;
    ArTrackingRisk(){this(ArAccuracyProfile.ACTIVE);}
    ArTrackingRisk(ArAccuracyProfile accuracy){this.accuracy=java.util.Objects.requireNonNull(accuracy);}
    private Object anchor;
    private int generation=-1;
    private long lastCheck=-1,lastMotionFrame=-1,fastSince=-1,slowSince=-1;
    private float[] lastQuaternion;
    private boolean fast,far;
    private int drift,misses;
    private long warnings,reinforcementCaptures;
    private long reinforcementUntil=-1;
    private double lastDiscrepancy=Double.NaN;
    private Level level=Level.NONE;
    void reset(){anchor=null;generation=-1;lastCheck=-1;lastMotionFrame=-1;fastSince=slowSince=-1;
        lastQuaternion=null;fast=far=false;drift=misses=0;level=Level.NONE;
        reinforcementUntil=-1;lastDiscrepancy=Double.NaN;}
    void observe(long now,int generation,Object identity,long frameTime,float[] quaternion,boolean far){
        if(identity==null||quaternion==null||quaternion.length!=4){reset();return;}
        if(anchor!=identity||this.generation!=generation){reset();anchor=identity;this.generation=generation;}
        this.far=far;
        if(far)reinforcementUntil=now+10000;
        if(lastCheck>=0&&(now<lastCheck||now-lastCheck>12000)){lastCheck=-1;drift=misses=0;}
        if(lastMotionFrame<0||frameTime-lastMotionFrame>=200_000_000L){
            boolean moving=lastQuaternion!=null&&LocalReferenceCameraGuide.movingTooFast(lastMotionFrame,lastQuaternion,frameTime,quaternion);
            if(moving){
                slowSince=-1;if(fastSince<0)fastSince=now;
                if(now-fastSince>=400)fast=true;
            }else{
                fastSince=-1;if(slowSince<0)slowSince=now;
                if(now-slowSince>=800)fast=false;
            }
            lastQuaternion=quaternion.clone();lastMotionFrame=frameTime;
        }
        update();
    }
    void checked(long now,Object identity,double discrepancy){
        if(identity==null||anchor!=identity||now<=lastCheck)return;
        if(lastCheck>=0&&now-lastCheck>12000)drift=misses=0;
        lastCheck=now;lastDiscrepancy=discrepancy;
        if(!Double.isFinite(discrepancy)||discrepancy<0){misses=Math.min(2,misses+1);drift=0;
            if(misses>=2)reinforcementUntil=now+10000;}
        else{
            misses=0;
            // Relative to the active profile: 3 cm for 5 cm, 1.8 cm for 3 cm.
            if(discrepancy>=accuracy.maxMetres)drift=2;
            else if(discrepancy>=accuracy.maxMetres*.6)drift=Math.min(2,drift+1);
            else if(discrepancy<=accuracy.maxMetres*.4)drift=0;
        }
        update();
    }
    private void update(){
        Level next=drift>=2?Level.DRIFT:fast?Level.MOTION:misses>=2?Level.WEAK_EVIDENCE:far?Level.DISTANCE:Level.NONE;
        if(next!=level&&next!=Level.NONE)warnings++;
        level=next;
    }
    Level level(){return level;}
    boolean checkSoon(){return (level==Level.DRIFT||level==Level.WEAK_EVIDENCE)&&!fast;}
    // Historical deficits are used only after a fresh coverage assessment.
    void requestReinforcement(long now){if(anchor!=null)reinforcementUntil=Math.max(reinforcementUntil,now+10000);}
    // A weak or distant area can request more observations, but only after a
    // recent independent low-discrepancy check in this same workspace.
    boolean reinforce(long now){
        return now<=reinforcementUntil&&reinforceForCoverage(now);
    }
    // A freshly assessed local deficit does not extend the general risk
    // timer into other cells. Require the same independent pose agreement.
    boolean reinforceForCoverage(long now){
        return anchor!=null&&!fast&&fastSince<0&&drift==0&&misses==0
                &&lastCheck>=0&&now>=lastCheck&&now-lastCheck<=5000
                &&Double.isFinite(lastDiscrepancy)&&lastDiscrepancy>=0
                &&lastDiscrepancy<=accuracy.maxMetres*.4;
    }
    void reinforcementCaptured(){reinforcementCaptures++;}
    String report(){return "Spatial AI · Tracking-Risiko: "+level.name()+" · Warnwechsel "+warnings+
        " · auffällige Kontrollposen "+drift+" · fehlende Kontrollposen "+misses+
        " · zusätzliche Referenzbild-Aufträge "+reinforcementCaptures+" (Hinweis, keine Genauigkeitsmessung)";}
}
