package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.util.ArrayList;

/** Confirm a small project-relative correction, never compare stale world frames.
 * Each sample is rawAnchorToWorld^-1 * independentlyObservedProjectToWorld. */
final class ArVisualCorrectionGate {
    private static final long MAX_GAP=3_000_000_000L, MAX_SPAN=8_000_000_000L;
    private static final double MAX_SPREAD=.02, MAX_ANGLE=Math.toRadians(1);
    private final ArrayList<Pose> poses=new ArrayList<>(4);
    private long last=-1,first=-1,revision=-1;
    private int generation=-1,required;
    private Object anchor;
    void reset(){poses.clear();last=first=revision=-1;generation=-1;required=0;anchor=null;}
    int count(){return poses.size();}
    static Pose relative(Pose expected,Pose independent){return expected.inverse().compose(independent);}
    static boolean bounded(Pose correction,ArWorkspacePoseGate.Geometry geometry){
        return boundedTransition(Pose.makeTranslation(0,0,0),correction,geometry);
    }
    static boolean boundedTransition(Pose previous,Pose target,ArWorkspacePoseGate.Geometry geometry){
        if(previous==null||target==null||geometry==null||!geometry.available())return false;
        double displacement=geometry.displacement(previous,target);
        return Double.isFinite(displacement)&&displacement<=ArWorkspacePoseGate.WORKING_M
                &&angle(previous,target)<=Math.toRadians(3);
    }
    private static double angle(Pose a,Pose b){
        float[] x=a.getRotationQuaternion(),y=b.getRotationQuaternion();
        double dot=0,xx=0,yy=0;
        for(int i=0;i<4;i++){dot+=(double)x[i]*y[i];xx+=(double)x[i]*x[i];yy+=(double)y[i]*y[i];}
        return 2*Math.acos(Math.min(1,Math.abs(dot)/Math.sqrt(xx*yy)));
    }
    Pose accept(long timestamp,Pose relative,int inliers,int matches,ArWorkspacePoseGate.Geometry geometry,
                long mapRevision,int sessionGeneration,Object anchorIdentity){
        if(anchorIdentity==null||timestamp<=0){reset();return null;}
        if(anchor!=anchorIdentity||revision!=mapRevision||generation!=sessionGeneration){
            reset();anchor=anchorIdentity;revision=mapRevision;generation=sessionGeneration;
        }
        if(timestamp<=last)return null;
        if(last>=0&&(timestamp-last>MAX_GAP||timestamp-first>MAX_SPAN)){poses.clear();required=0;first=-1;}
        last=timestamp;
        int need=LocalReferenceRouteMath.requiredFrames(inliers,matches);
        if(need==0||!bounded(relative,geometry)){poses.clear();required=0;first=-1;return null;}
        for(Pose previous:poses){
            if(!bounded(previous,geometry)||geometry.displacement(previous,relative)>MAX_SPREAD||angle(previous,relative)>MAX_ANGLE){
                poses.clear();required=0;first=-1;break;
            }
        }
        if(poses.isEmpty())first=timestamp;
        poses.add(relative);required=Math.max(required,need);
        if(poses.size()<required)return null;
        // Use the newest independently corroborated correction, not a stale
        // world-frame average. Current geometry is rechecked before applying.
        poses.clear();required=0;first=-1;
        return relative;
    }
}
