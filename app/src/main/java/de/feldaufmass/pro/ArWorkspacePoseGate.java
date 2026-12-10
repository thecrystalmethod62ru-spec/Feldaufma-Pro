package de.feldaufmass.pro;

import com.google.ar.core.Pose;

/** Holds the confirmed OpenCV workspace through transient ARCore anchor changes.
 * This is a temporal check, not another independent visual registration. */
final class ArWorkspacePoseGate {
    private static final double STEP_M=.02, STEP_RAD=Math.toRadians(.10);
    // Working tolerance for documented AR geometry, not surveyed accuracy.
    static final double WORKING_M=ArAccuracyProfile.ACTIVE.maxMetres, EXCELLENT_M=.02, WARNING_M=.10;
    // Only a coarse orientation sanity limit; metric point displacement is
    // the primary gate. Without geometry keep the original strict fallback.
    private static final double MAX_BOUNDED_RAD=Math.toRadians(3);
    private static final double FAST_RAD=Math.toRadians(.75);
    private static final double GEOMETRY_AGREEMENT_M=.01;
    private static final double GEOMETRY_AGREEMENT_RAD=Math.toRadians(.5);
    private static final double AGREEMENT_M=.008, AGREEMENT_RAD=Math.toRadians(.04);
    private static final long MIN_NS=200_000_000L, MAX_GAP_NS=150_000_000L;
    private static final int MIN_FRAMES=5;
    private Pose accepted, confirmedBaseline, candidate;
    private long timestamp=-1, started=-1;
    private int frames, detected, rejected, confirmed;
    private double maxMetres,maxRadians,maxGeometryMetres;
    private int boundedCorrections;
    private double acceptedGeometryMetres,observedGeometryMetres;
    private boolean geometryKnown;
    private boolean pending, recheckRequired;
    private Pose netVisualCorrection;
    private boolean fullRegistrationRequired;
    private void requireFullRegistration(){
        fullRegistrationRequired=true;pending=true;recheckRequired=true;
        geometryKnown=false;observedGeometryMetres=Double.POSITIVE_INFINITY;interrupt();
    }
    boolean acceptBackground(Pose target,Pose relative,Geometry geometry){
        if(fullRegistrationRequired||!valid(relative)||!valid(target)
                ||!ArVisualCorrectionGate.boundedTransition(accepted,target,geometry))return false;
        // A later expansion of the route must not hide an already excessive
        // accumulated correction by applying an opposing incremental sample.
        if(netVisualCorrection!=null&&!ArVisualCorrectionGate.bounded(netVisualCorrection,geometry)){
            requireFullRegistration();return false;
        }
        Pose net=netVisualCorrection==null?relative:netVisualCorrection.compose(relative);
        if(!ArVisualCorrectionGate.bounded(net,geometry)){
            requireFullRegistration();
            return false;
        }
        seed(target);
        netVisualCorrection=net;
        return true;
    }
    void seed(Pose pose){clear();accepted=pose;confirmedBaseline=pose;}
    void clear(){netVisualCorrection=null;fullRegistrationRequired=false;accepted=null;confirmedBaseline=null;candidate=null;timestamp=-1;started=-1;frames=0;pending=false;recheckRequired=false;acceptedGeometryMetres=observedGeometryMetres=0;geometryKnown=false;}
    void interrupt(){candidate=null;frames=0;started=-1;}
    boolean pending(){return pending;}
    boolean recheckRequired(){return recheckRequired;}
    boolean backgroundCheckAdvised(){return geometryKnown&&!pending&&acceptedGeometryMetres>EXCELLENT_M;}
    boolean warningPreviewAllowed(){return pending&&geometryKnown&&observedGeometryMetres<=WARNING_M;}
    double acceptedGeometryMetres(){return acceptedGeometryMetres;}
    /** Exact for small routes; for larger geometry the eight enclosing box
     * corners give a conservative bound on the norm of an affine displacement. */
    static final class Geometry {
        private static final int EXACT_LIMIT=64;
        private final double[] xyz=new double[3*EXACT_LIMIT],min=new double[3],max=new double[3];
        private int size;
        private boolean invalid;
        void reset(){
            size=0;invalid=false;
            java.util.Arrays.fill(min,Double.POSITIVE_INFINITY);
            java.util.Arrays.fill(max,Double.NEGATIVE_INFINITY);
        }
        Geometry(){reset();}
        void add(double x,double y,double z){
            if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z)){invalid=true;return;}
            if(size<EXACT_LIMIT){xyz[3*size]=x;xyz[3*size+1]=y;xyz[3*size+2]=z;}
            if(size<=EXACT_LIMIT)size++;
            min[0]=Math.min(min[0],x);min[1]=Math.min(min[1],y);min[2]=Math.min(min[2],z);
            max[0]=Math.max(max[0],x);max[1]=Math.max(max[1],y);max[2]=Math.max(max[2],z);
        }
        boolean available(){return size>0&&!invalid;}
        float[][] replayPoints(){
            int n=available()?(size<=EXACT_LIMIT?size:8):0;
            float[][] points=new float[n][3];
            for(int i=0;i<n;i++)for(int axis=0;axis<3;axis++)
                points[i][axis]=(float)(size<=EXACT_LIMIT?xyz[3*i+axis]:
                    ((i&(1<<axis))==0?min[axis]:max[axis]));
            return points;
        }
        double displacement(Pose a,Pose b){
            if(!available())return Double.POSITIVE_INFINITY;
            double[] ra=matrix(a),rb=matrix(b);
            for(int i=0;i<9;i++)rb[i]-=ra[i];
            double dx=(double)b.tx()-a.tx(),dy=(double)b.ty()-a.ty(),dz=(double)b.tz()-a.tz();
            double largest=0;
            int n=size<=EXACT_LIMIT?size:8;
            for(int i=0;i<n;i++){
                double x=size<=EXACT_LIMIT?xyz[3*i]:((i&1)==0?min[0]:max[0]);
                double y=size<=EXACT_LIMIT?xyz[3*i+1]:((i&2)==0?min[1]:max[1]);
                double z=size<=EXACT_LIMIT?xyz[3*i+2]:((i&4)==0?min[2]:max[2]);
                double u=dx+rb[0]*x+rb[1]*y+rb[2]*z;
                double v=dy+rb[3]*x+rb[4]*y+rb[5]*z;
                double w=dz+rb[6]*x+rb[7]*y+rb[8]*z;
                largest=Math.max(largest,Math.hypot(Math.hypot(u,v),w));
            }
            return largest;
        }
        private static double[] matrix(Pose p){
            float[] q=p.getRotationQuaternion();
            double x=q[0],y=q[1],z=q[2],w=q[3],s=2/(x*x+y*y+z*z+w*w);
            return new double[]{1-s*(y*y+z*z),s*(x*y-z*w),s*(x*z+y*w),
                s*(x*y+z*w),1-s*(x*x+z*z),s*(y*z-x*w),
                s*(x*z-y*w),s*(y*z+x*w),1-s*(x*x+y*y)};
        }
    }
    Pose observe(long time,Pose raw){return observe(time,raw,null);}
    Pose observe(long time,Pose raw,Geometry geometry){
        if(fullRegistrationRequired||time<=0||time<=timestamp)return accepted;
        if(timestamp>=0&&time-timestamp>MAX_GAP_NS)interrupt();
        timestamp=time;
        // Re-evaluate the independent correction budget over newly added
        // geometry, even when the ARCore anchor itself has not moved.
        if(netVisualCorrection!=null&&geometry!=null&&
                !ArVisualCorrectionGate.bounded(netVisualCorrection,geometry)){
            requireFullRegistration();return accepted;
        }
        if(accepted==null||!valid(raw)){interrupt();geometryKnown=false;observedGeometryMetres=Double.POSITIVE_INFINITY;if(accepted!=null)pending=true;return accepted;}
        double metres=distance(accepted,raw), radians=angle(accepted,raw);
        // Compare with the last confirmed baseline as well: small consecutive
        // changes must not bypass the jump gate by accumulating frame by frame.
        double baselineMetres=distance(confirmedBaseline,raw), baselineRadians=angle(confirmedBaseline,raw);
        boolean hasGeometry=geometry!=null&&geometry.available();
        double geometryStep=hasGeometry?geometry.displacement(accepted,raw):0;
        double geometryBaseline=hasGeometry?geometry.displacement(confirmedBaseline,raw):0;
        double geometryMax=Math.max(geometryStep,geometryBaseline);
        geometryKnown=hasGeometry&&Double.isFinite(geometryMax);
        observedGeometryMetres=geometryKnown?geometryMax:Double.POSITIVE_INFINITY;
        if(geometryKnown)maxGeometryMetres=Math.max(maxGeometryMetres,geometryMax);
        boolean bounded=hasGeometry
                ?geometryKnown&&geometryMax<=WORKING_M&&radians<=MAX_BOUNDED_RAD&&baselineRadians<=MAX_BOUNDED_RAD
                :geometry==null&&metres<=STEP_M&&baselineMetres<=STEP_M&&radians<=STEP_RAD&&baselineRadians<=STEP_RAD;
        // Small steps may follow the anchor without interruption, while the
        // independent baseline is never moved by an ARCore-only correction.
        boolean immediate=hasGeometry?geometryStep<=EXCELLENT_M&&radians<=FAST_RAD:radians<=STEP_RAD;
        if(bounded&&immediate&&!recheckRequired){
            if(pending)rejected++;
            pending=false;recheckRequired=false;interrupt();accepted=raw;
            acceptedGeometryMetres=hasGeometry?geometryBaseline:0;return accepted;
        }
        // A return to the already accepted transform can clear a rejected
        // observation without treating a new large jump as verified.
        if(bounded&&recheckRequired&&metres<=AGREEMENT_M&&radians<=AGREEMENT_RAD
                &&(!hasGeometry||geometryStep<=GEOMETRY_AGREEMENT_M)){
            rejected++;pending=false;recheckRequired=false;interrupt();accepted=raw;
            acceptedGeometryMetres=hasGeometry?geometryBaseline:0;return accepted;
        }
        maxMetres=Math.max(maxMetres,Math.max(metres,baselineMetres));maxRadians=Math.max(maxRadians,Math.max(radians,baselineRadians));
        if(!pending){detected++;pending=true;}
        boolean agrees=candidate!=null&&(hasGeometry
                ?geometry.displacement(candidate,raw)<=GEOMETRY_AGREEMENT_M&&angle(candidate,raw)<=GEOMETRY_AGREEMENT_RAD
                :distance(candidate,raw)<=AGREEMENT_M&&angle(candidate,raw)<=AGREEMENT_RAD);
        if(!agrees){
            candidate=raw;frames=1;started=time;return accepted;
        }
        frames++;
        if(frames>=MIN_FRAMES&&time-started>=MIN_NS){
            if(bounded&&!recheckRequired){
                boundedCorrections++;pending=false;interrupt();accepted=raw;
                acceptedGeometryMetres=hasGeometry?geometryBaseline:0;return accepted;
            }
            // Temporal agreement alone is not a metric validation. Hold the last
            // trusted transform until OpenCV independently registers again.
            if(!recheckRequired)confirmed++;
            recheckRequired=true;
        }
        return accepted;
    }
    String report(){return String.format(java.util.Locale.GERMANY,
        "OpenCV · Ankersprung: %d erkannt · %d zurückgekehrt · %d stabil, OpenCV-Prüfung nötig · max. %.2f cm / %.3f° · Geometrie max. %.2f cm · kleine Korrekturen %d · akzeptierte Abweichung %.2f cm · %s",
        detected,rejected,confirmed,maxMetres*100,Math.toDegrees(maxRadians),maxGeometryMetres*100,boundedCorrections,acceptedGeometryMetres*100,recheckRequired?"OpenCV-Neuregistrierung nötig":pending?"Prüfung läuft":backgroundCheckAdvised()?"Arbeitsbereich 2–"+ArAccuracyProfile.ACTIVE.centimetres+" cm · Kontrollprüfung empfohlen":"keine offene Prüfung");}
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
