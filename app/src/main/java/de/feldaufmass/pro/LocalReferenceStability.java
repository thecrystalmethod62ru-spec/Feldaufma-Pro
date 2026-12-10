package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.util.List;
import java.util.ArrayList;

/** Session-local gate; never applies an unverified visual pose. */
final class LocalReferenceStability {
    enum ResetCause { NONE, MISSING_POSE, EXPIRED, INVALID_INPUT, ROTATION, GEOMETRY }
    private ResetCause lastResetCause=ResetCause.NONE;
    ResetCause lastResetCause(){return lastResetCause;}
    private void clearFor(ResetCause cause){
        if(!sequence.isEmpty()&&lastResetCause==ResetCause.NONE)lastResetCause=cause;
        clearSequence();
    }
    private final ArAccuracyProfile accuracy;
    LocalReferenceStability(){this(ArAccuracyProfile.ACTIVE);}
    LocalReferenceStability(ArAccuracyProfile accuracy){this.accuracy=java.util.Objects.requireNonNull(accuracy);}
    private final ArrayList<Pose> sequence=new ArrayList<>(4);
    private double maxDeviation;
    private static final double MIN_VIEW_BASELINE_M=.08;
    private static final int MAX_EVIDENCE_FRAMES=8;
    private final ArrayList<float[]> cameraPositions=new ArrayList<>(MAX_EVIDENCE_FRAMES);
    private boolean returned, awaitingParallax,photoGapUsed;
    private long photoBridges;
    private long missing, invalid, expired, repeated, rotationRejected, geometryRejected, parallaxWaits, confirmations, precisionWaits;
    private int peakCount;
    private double largestRejectedCm,largestRejectedDeg,largestBaselineM;
    String diagnostic(){
        return String.format(java.util.Locale.GERMANY,
            "OpenCV · Positionsbestätigung: max. %d Bilder · keine Pose %d · ungültig %d · Zeitlimit %d · doppelt/alt %d · Rotation %d (max. %.2f°) · Geometrie %d (max. geprüfte %.2f cm) · Bestätigung ohne 8-cm-Basis %d (max. %.2f cm) · Zusatzbilder (Streuung) %d · bestätigt %d · Foto-Zwischenprüfung %d",
            peakCount,missing,invalid,expired,repeated,rotationRejected,largestRejectedDeg,geometryRejected,largestRejectedCm,
            parallaxWaits,largestBaselineM*100,precisionWaits,confirmations,photoBridges);
    }
    static boolean sameCaptureFrame(Pose before,Pose after){
        if(before==null||after==null)return false;
        Pose delta=after.compose(before.inverse());
        double distance=Math.sqrt((double)delta.tx()*delta.tx()+(double)delta.ty()*delta.ty()+(double)delta.tz()*delta.tz());
        float[] q=delta.getRotationQuaternion();
        double angle=2*Math.atan2(Math.sqrt((double)q[0]*q[0]+(double)q[1]*q[1]+(double)q[2]*q[2]),Math.abs(q[3]));
        return Double.isFinite(distance)&&Double.isFinite(angle)&&distance<=.02&&angle<=Math.toRadians(.25);
    }
    boolean awaitingParallax(){return awaitingParallax;}
    double deviationCm(){return 100*Math.sqrt(maxDeviation);}
    private int count, required;
    // Generous relative to the 5 s thermal-throttle interval; field tune if needed.
    private static final long MAX_GAP_NS=20_000_000_000L;
    private static final long MAX_SEQUENCE_NS=45_000_000_000L;
    private long timestamp=-1,sequenceStart=-1;
    private void clearSequence(){maxDeviation=0;sequence.clear();cameraPositions.clear();count=0;required=0;sequenceStart=-1;returned=false;awaitingParallax=false;photoGapUsed=false;}
    void reset(){clearSequence();timestamp=-1;lastResetCause=ResetCause.NONE;}
    int count(){return count;}
    int requiredCount(){return required;}
    // The solver runs asynchronously; the image must still be recent when
    // its result reaches the render thread, independently of sequence age.
    static boolean resultFresh(long captured,long live){
        return captured>0&&live>=captured&&live-captured<=MAX_GAP_NS;
    }
    void discardResult(long captured){
        clearSequence();
        if(captured>=0)timestamp=Math.max(timestamp,captured);
    }
    // Compute relative displacement directly in double precision rather
    // than subtracting two separately rounded ARCore world coordinates.
    private static double[] rotation(float[] q,double normSquared){
        double x=q[0],y=q[1],z=q[2],w=q[3],s=2/normSquared;
        return new double[]{
            1-s*(y*y+z*z),s*(x*y-z*w),s*(x*z+y*w),
            s*(x*y+z*w),1-s*(x*x+z*z),s*(y*z-x*w),
            s*(x*z-y*w),s*(y*z+x*w),1-s*(x*x+y*y)
        };
    }
    // Average only the already mutually consistent rigid poses. Align
    // quaternion signs first and normalize; do not modify project points.
    private Pose consensus(){
        double[] translation=new double[3],quaternion=new double[4];
        float[] reference=sequence.get(0).getRotationQuaternion();
        for(Pose pose:sequence){
            float[] t=pose.getTranslation(),q=pose.getRotationQuaternion();
            double dot=0;for(int i=0;i<4;i++)dot+=(double)reference[i]*q[i];
            double sign=dot<0?-1:1;
            for(int i=0;i<3;i++)translation[i]+=t[i];
            for(int i=0;i<4;i++)quaternion[i]+=sign*q[i];
        }
        double norm=0;for(double v:quaternion)norm+=v*v;norm=Math.sqrt(norm);
        if(!Double.isFinite(norm)||norm<1e-8)return sequence.get(0);
        float[] t=new float[3],q=new float[4];
        for(int i=0;i<3;i++)t[i]=(float)(translation[i]/sequence.size());
        for(int i=0;i<4;i++)q[i]=(float)(quaternion[i]/norm);
        return new Pose(t,q);
    }
    Pose accept(long frameTimestamp, Pose candidate, int inliers, int matches, List<float[]> points){
        return acceptInternal(frameTimestamp,candidate,inliers,matches,points,null,false,false,false,0);
    }
    Pose accept(long frameTimestamp, Pose candidate, int inliers, int matches, List<float[]> points,float[] cameraPosition){
        return acceptInternal(frameTimestamp,candidate,inliers,matches,points,cameraPosition,true,false,false,0);
    }
    Pose accept(long frameTimestamp, Pose candidate, int inliers, int matches,List<float[]> points,float[] cameraPosition,boolean preferPrecision){
        return acceptInternal(frameTimestamp,candidate,inliers,matches,points,cameraPosition,true,preferPrecision,false,0);
    }
    // Cross-map reconciliation requires a second physical viewpoint, unlike
    // normal stationary recovery. No pose is applied by this evidence gate.
    Pose acceptCrossMap(long timestamp,Pose relative,int inliers,int matches,List<float[]> points,float[] cameraInProject){
        return acceptInternal(timestamp,relative,inliers,matches,points,cameraInProject,true,true,true,0);
    }
    // Weak historical provenance asks for one extra mutually consistent frame.
    // Unknown legacy metadata uses the same conservative path.
    static int provenanceExtraFrames(int inliers,int stableInliers){
        return inliers>0&&(stableInliers<6||2L*stableInliers<inliers)?1:0;
    }
    Pose acceptRecovery(long time,Pose candidate,int inliers,int matches,List<float[]> points,float[] cameraPosition,int stableInliers){
        return acceptInternal(time,candidate,inliers,matches,points,cameraPosition,true,false,false,
                provenanceExtraFrames(inliers,stableInliers));
    }
    // At most one photo-only gap per confirmed sequence. It must agree with
    // every existing metric pose, but never contributes to its count or mean.
    boolean bridgePhoto(long time,Pose advisory,List<float[]> points){
        if(time<=timestamp)return false;
        long previousTime=timestamp;timestamp=time;
        if(sequence.isEmpty()||returned||photoGapUsed||advisory==null||points==null||points.isEmpty()
                ||time-previousTime>MAX_GAP_NS||time-sequenceStart>MAX_SEQUENCE_NS){
            clearSequence();return false;
        }
        float[] q=advisory.getRotationQuaternion(),t=advisory.getTranslation();
        double norm=0;
        for(float v:q){if(!Float.isFinite(v)){clearSequence();return false;}norm+=(double)v*v;}
        for(float v:t)if(!Float.isFinite(v)){clearSequence();return false;}
        if(Math.abs(norm-1)>.01){clearSequence();return false;}
        double[] r=rotation(q,norm);
        for(Pose previous:sequence){
            float[] a=previous.getRotationQuaternion(),ta=previous.getTranslation();
            double dot=0,na=0;for(int i=0;i<4;i++){dot+=(double)a[i]*q[i];na+=(double)a[i]*a[i];}
            double angle=2*Math.acos(Math.min(1,Math.abs(dot)/Math.sqrt(na*norm)));
            if(!Double.isFinite(angle)||angle>Math.toRadians(3)){clearSequence();return false;}
            double[] ra=rotation(a,na);
            for(float[] p:points){
                if(p==null||p.length!=3){clearSequence();return false;}
                double d=0;
                for(int i=0;i<3;i++){
                    double v=(double)t[i]-ta[i];
                    for(int k=0;k<3;k++)v+=(r[3*i+k]-ra[3*i+k])*p[k];
                    d+=v*v;
                }
                // A bridge uses half the working tolerance, including the future 3 cm profile.
                if(!Double.isFinite(d)||d>accuracy.precisionSquared()){clearSequence();return false;}
            }
        }
        photoGapUsed=true;photoBridges++;return true;
    }
    private Pose acceptInternal(long frameTimestamp, Pose candidate, int inliers, int matches,List<float[]> points,float[] cameraPosition,boolean trackViewBaseline,boolean preferPrecision,boolean requireParallax,int extraFrames){
        lastResetCause=ResetCause.NONE;
        if(frameTimestamp<0||frameTimestamp<=timestamp){repeated++;return null;}
        if(!sequence.isEmpty()&&(frameTimestamp-timestamp>MAX_GAP_NS
                ||frameTimestamp-sequenceStart>MAX_SEQUENCE_NS)){expired++;clearFor(ResetCause.EXPIRED);}
        timestamp=frameTimestamp;
        int need=LocalReferenceRouteMath.requiredFrames(inliers,matches);
        // A failed observation invalidates the sequence, but must not reopen
        // the timestamp window for a delayed or duplicate result.
        if(candidate==null){missing++;clearFor(ResetCause.MISSING_POSE);return null;}
        if(need==0||points==null||points.isEmpty()){invalid++;clearFor(ResetCause.INVALID_INPUT);return null;}
        for(float v:candidate.getTranslation())if(!Float.isFinite(v)){invalid++;clearFor(ResetCause.INVALID_INPUT);return null;}
        double norm=0;
        for(float v:candidate.getRotationQuaternion()){
            if(!Float.isFinite(v)){invalid++;clearFor(ResetCause.INVALID_INPUT);return null;}
            norm+=(double)v*v;
        }
        if(Math.abs(norm-1)>0.01){invalid++;clearFor(ResetCause.INVALID_INPUT);return null;}
        for(float[] p:points){
            if(p==null||p.length!=3){invalid++;clearFor(ResetCause.INVALID_INPUT);return null;}
            for(float v:p)if(!Float.isFinite(v)){invalid++;clearFor(ResetCause.INVALID_INPUT);return null;}
        }
        if(trackViewBaseline){
            if(cameraPosition==null||cameraPosition.length!=3){invalid++;clearFor(ResetCause.INVALID_INPUT);return null;}
            for(float v:cameraPosition)if(!Float.isFinite(v)){invalid++;clearFor(ResetCause.INVALID_INPUT);return null;}
        }
        // A returned confirmation is single-use. Camera motion is advisory, not a gate.
        if(returned)clearSequence();
        boolean consistent=!sequence.isEmpty();
        ResetCause inconsistency=ResetCause.NONE;
        double deviation=maxDeviation;
        for(Pose previous:sequence){
            float[] a=previous.getRotationQuaternion(),b=candidate.getRotationQuaternion();
            double dot=0,na=0,nb=0;
            for(int i=0;i<4;i++){dot+=(double)a[i]*b[i];na+=(double)a[i]*a[i];nb+=(double)b[i]*b[i];}
            double angle=2*Math.acos(Math.min(1,Math.abs(dot)/Math.sqrt(na*nb)));
            if(angle>Math.toRadians(3)){
                rotationRejected++;largestRejectedDeg=Math.max(largestRejectedDeg,Math.toDegrees(angle));
                inconsistency=ResetCause.ROTATION;consistent=false;break;
            }
            double[] ra=rotation(a,na),rb=rotation(b,nb);
            float[] ta=previous.getTranslation(),tb=candidate.getTranslation();
            for(int i=0;i<9;i++)rb[i]-=ra[i];
            for(float[] p:points){
                double d=0;
                for(int i=0;i<3;i++){
                    double v=(double)tb[i]-ta[i];
                    for(int k=0;k<3;k++)v+=rb[3*i+k]*p[k];
                    d+=v*v;
                }
                if(!accuracy.acceptsSquared(d)){geometryRejected++;if(Double.isFinite(d))largestRejectedCm=Math.max(largestRejectedCm,100*Math.sqrt(d));inconsistency=ResetCause.GEOMETRY;consistent=false;break;}
                deviation=Math.max(deviation,d);
            }
            if(!consistent)break;
        }
        if(!consistent)clearFor(inconsistency);
        else maxDeviation=deviation;
        if(sequence.isEmpty())sequenceStart=frameTimestamp;
        if(sequence.size()>=MAX_EVIDENCE_FRAMES){
            // Preserve the initial view and bound memory/comparison cost.
            sequence.remove(1);
            if(!cameraPositions.isEmpty())cameraPositions.remove(1);
        }
        sequence.add(candidate);
        if(trackViewBaseline)cameraPositions.add(cameraPosition.clone());
        count=sequence.size();required=Math.max(required,need+extraFrames);peakCount=Math.max(peakCount,count);
        boolean diverse=!trackViewBaseline;
        for(int i=0;i<cameraPositions.size();i++)
            for(int j=0;j<i;j++){
                float[] a=cameraPositions.get(i),b=cameraPositions.get(j);
                double dx=(double)a[0]-b[0],dy=(double)a[1]-b[1],dz=(double)a[2]-b[2];
                double squared=dx*dx+dy*dy+dz*dz;
                largestBaselineM=Math.max(largestBaselineM,Math.sqrt(squared));
                diverse|=squared>=MIN_VIEW_BASELINE_M*MIN_VIEW_BASELINE_M;
            }
        // Restore the original stationary recovery behaviour. A small or
        // narrow scene may never provide an 8 cm baseline even with a valid
        // pose. Keep all-pair geometric checks; report the missing baseline
        // without blocking the registration.
        int target=required+(preferPrecision&&maxDeviation>accuracy.precisionSquared()?2:0);
        if(count>=required&&count<target)precisionWaits++;
        if(count>=target&&!diverse)parallaxWaits++;
        awaitingParallax=requireParallax&&count>=target&&!diverse;
        returned=count>=target&&!awaitingParallax;
        if(returned)confirmations++;
        return returned?consensus():null;
    }
}
