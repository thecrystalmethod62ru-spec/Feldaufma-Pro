package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.util.List;

/** Session-local gate; never applies an unverified visual pose. */
final class LocalReferenceStability {
    private Pose baseline;
    private double maxDeviation;
    double deviationCm(){return 100*Math.sqrt(maxDeviation);}
    private int count, required;
    private long timestamp=-1;
    void reset(){maxDeviation=0;baseline=null;count=0;required=0;timestamp=-1;}
    int count(){return count;}
    Pose accept(long frameTimestamp, Pose candidate, int inliers, int matches, List<float[]> points){
        if(frameTimestamp<=timestamp)return null;
        timestamp=frameTimestamp;
        int need=LocalReferenceRouteMath.requiredFrames(inliers,matches);
        if(candidate==null||need==0){baseline=null;count=0;required=0;return null;}
        for(float v:candidate.getTranslation())if(!Float.isFinite(v)){reset();return null;}
        for(float v:candidate.getRotationQuaternion())if(!Float.isFinite(v)){reset();return null;}
        boolean consistent=baseline!=null;
        if(consistent){
            float[] a=baseline.getRotationQuaternion(),b=candidate.getRotationQuaternion();
            double dot=0;for(int i=0;i<4;i++)dot+=a[i]*b[i];
            consistent=2*Math.acos(Math.min(1,Math.abs(dot)))<=Math.toRadians(3);
            if(points==null||points.isEmpty())consistent=false;
            else for(float[] p:points){
                float[] x=baseline.transformPoint(p),y=candidate.transformPoint(p);
                double d=0;for(int i=0;i<3;i++){double v=x[i]-y[i];d+=v*v;}
                maxDeviation=Math.max(maxDeviation,d);
                if(!Double.isFinite(d)||d>0.0025){consistent=false;break;}
            }
        }
        if(!consistent){maxDeviation=0;baseline=candidate;count=1;required=need;}
        else{count++;required=Math.max(required,need);}
        return count>=required?candidate:null;
    }
}
