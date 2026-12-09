package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.util.List;

/** Consecutive independent camera frames must agree across the entire saved geometry. */
final class LocalReferenceStability {
    private Pose baseline;
    private long lastTimestamp;
    private int count, required;
    private double maxShift=Double.NaN;
    void reset(){baseline=null;lastTimestamp=0;count=0;required=0;maxShift=Double.NaN;}
    int count(){return count;}
    int required(){return required;}
    double maxShift(){return maxShift;}
    Pose accept(long timestamp, Pose candidate, int inliers, int matches, List<float[]> geometry){
        if(timestamp<=0||timestamp<=lastTimestamp)return null;
        if(lastTimestamp>0&&timestamp-lastTimestamp>2_000_000_000L)reset();
        lastTimestamp=timestamp;
        int needed=LocalReferenceRouteMath.requiredFrames(inliers,matches);
        if(candidate==null||needed==0||geometry==null||geometry.isEmpty()){
            baseline=null;count=0;required=0;maxShift=Double.NaN;return null;
        }
        for(float[] p:geometry){
            if(p==null||p.length!=3){reset();return null;}
            for(float v:p)if(!Float.isFinite(v)){reset();return null;}
        }
        if(baseline!=null){
            float[] a=baseline.getRotationQuaternion(),b=candidate.getRotationQuaternion();
            double dot=0;for(int i=0;i<4;i++)dot+=a[i]*b[i];
            double angle=2*Math.acos(Math.min(1,Math.abs(dot)));
            maxShift=0;
            for(float[] p:geometry){
                float[] u=baseline.transformPoint(p),v=candidate.transformPoint(p);
                double x=u[0]-v[0],y=u[1]-v[1],z=u[2]-v[2];
                maxShift=Math.max(maxShift,Math.sqrt(x*x+y*y+z*z));
            }
            if(Double.isFinite(maxShift)&&angle<=Math.toRadians(3)&&maxShift<=0.05){
                count++;required=Math.max(required,needed);
                return count>=required?baseline:null;
            }
        }
        baseline=candidate;count=1;required=needed;return null;
    }
}
