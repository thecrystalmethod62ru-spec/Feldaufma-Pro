package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.util.List;
import java.util.ArrayList;

/** Session-local gate; never applies an unverified visual pose. */
final class LocalReferenceStability {
    private final ArrayList<Pose> sequence=new ArrayList<>(4);
    private double maxDeviation;
    double deviationCm(){return 100*Math.sqrt(maxDeviation);}
    private int count, required;
    // Generous relative to the 5 s thermal-throttle interval; field tune if needed.
    private static final long MAX_GAP_NS=20_000_000_000L;
    private static final long MAX_SEQUENCE_NS=45_000_000_000L;
    private long timestamp=-1,sequenceStart=-1;
    private void clearSequence(){maxDeviation=0;sequence.clear();count=0;required=0;sequenceStart=-1;}
    void reset(){clearSequence();timestamp=-1;}
    int count(){return count;}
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
    Pose accept(long frameTimestamp, Pose candidate, int inliers, int matches, List<float[]> points){
        if(frameTimestamp<0||frameTimestamp<=timestamp)return null;
        if(!sequence.isEmpty()&&(frameTimestamp-timestamp>MAX_GAP_NS
                ||frameTimestamp-sequenceStart>MAX_SEQUENCE_NS))clearSequence();
        timestamp=frameTimestamp;
        int need=LocalReferenceRouteMath.requiredFrames(inliers,matches);
        // A failed observation invalidates the sequence, but must not reopen
        // the timestamp window for a delayed or duplicate result.
        if(candidate==null||need==0||points==null||points.isEmpty()){clearSequence();return null;}
        for(float v:candidate.getTranslation())if(!Float.isFinite(v)){clearSequence();return null;}
        double norm=0;
        for(float v:candidate.getRotationQuaternion()){
            if(!Float.isFinite(v)){clearSequence();return null;}
            norm+=(double)v*v;
        }
        if(Math.abs(norm-1)>0.01){clearSequence();return null;}
        for(float[] p:points){
            if(p==null||p.length!=3){clearSequence();return null;}
            for(float v:p)if(!Float.isFinite(v)){clearSequence();return null;}
        }
        // A returned confirmation is single-use.
        if(count>0&&count>=required)clearSequence();
        boolean consistent=!sequence.isEmpty();
        double deviation=maxDeviation;
        for(Pose previous:sequence){
            float[] a=previous.getRotationQuaternion(),b=candidate.getRotationQuaternion();
            double dot=0,na=0,nb=0;
            for(int i=0;i<4;i++){dot+=(double)a[i]*b[i];na+=(double)a[i]*a[i];nb+=(double)b[i]*b[i];}
            if(2*Math.acos(Math.min(1,Math.abs(dot)/Math.sqrt(na*nb)))>Math.toRadians(3)){
                consistent=false;break;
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
                if(!Double.isFinite(d)||d>0.0025){consistent=false;break;}
                deviation=Math.max(deviation,d);
            }
            if(!consistent)break;
        }
        if(!consistent)clearSequence();
        else maxDeviation=deviation;
        if(sequence.isEmpty())sequenceStart=frameTimestamp;
        sequence.add(candidate);
        count=sequence.size();required=Math.max(required,need);
        return count>=required?candidate:null;
    }
}
