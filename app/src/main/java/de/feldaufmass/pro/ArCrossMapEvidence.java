package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.util.Arrays;

/** Read-only evidence for a relation between a provisional and original map.
 * Input transforms and camera positions must be expressed in the provisional
 * project frame. Never applies a pose, writes a map, or authorizes a merge. */
final class ArCrossMapEvidence {
    private final LocalReferenceStability stability=new LocalReferenceStability();
    private Object anchor;
    private int generation=-1;
    private long last=-1;
    private static final long MAX_RESULT_AGE_NS=2_000_000_000L;

    void reset(){stability.reset();anchor=null;generation=-1;last=-1;}
    int count(){return stability.count();}
    int requiredCount(){return stability.requiredCount();}
    boolean awaitingParallax(){return stability.awaitingParallax();}
    double spreadCm(){return stability.deviationCm();}
    Pose observe(long captured,long live,int sessionGeneration,Object identity,Pose relative,
                 int inliers,int matches,ArWorkspacePoseGate.Geometry geometry,float[] cameraInProject){
        if(identity==null||generation!=sessionGeneration||anchor!=identity){
            reset();generation=sessionGeneration;anchor=identity;
        }
        if(captured<=0||live<captured||live-captured>MAX_RESULT_AGE_NS
                ||identity==null||geometry==null||!geometry.available()){
            stability.reset();return null;
        }
        if(captured<=last)return null;
        last=captured;
        return stability.acceptCrossMap(captured,relative,inliers,matches,
                Arrays.asList(geometry.replayPoints()),cameraInProject);
    }
}
