package de.feldaufmass.pro;

import android.content.Context;
import com.google.ar.core.Frame;
import com.google.ar.core.TrackingState;
import org.opencv.core.*;
import org.opencv.calib3d.Calib3d;

/** Experimental recovery only. Does not modify anchors or production measurements. */
final class LocalReferenceRecovery implements AutoCloseable {
    private final LocalReferenceStore store;
    private final LocalReferenceFeatures features;
    LocalReferenceRecovery(Context context) {
        store=new LocalReferenceStore(context);
        features=new LocalReferenceFeatures();
    }
    int save(Frame frame) throws Exception {
        try(LocalReferenceFeatures.Sample sample=features.capture(frame);
            LocalReferenceLandmarks map=LocalReferenceLandmarks.capture(frame,sample)){
            if(map.points.size()<12) {
                throw new IllegalStateException("Zu wenige Referenzmerkmale ("+map.points.size()+"/12). Bestehende Referenz bleibt erhalten. "+map.diagnostic);
            }
            store.save(map);
            return map.points.size();
        }
    }
    static final class Estimate {
        final double[] cameraPosition;
        final double[] cameraToProjectRotation;
        final int inliers;
        final double rmsPixels;
        Estimate(double[] p,double[] r,int n,double rms){
            cameraPosition=p;cameraToProjectRotation=r;inliers=n;rmsPixels=rms;
        }
    }
    Estimate recover(Frame frame) throws Exception {
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING)return null;
        try(LocalReferenceLandmarks map=store.load();
            LocalReferenceFeatures.Sample sample=features.capture(frame)){
            LocalReferenceExperiment.Result pose=LocalReferenceExperiment.solve(
                map.descriptors,map.points,sample.descriptors,sample.pixels,sample.intrinsics);
            if(pose==null)return null;
            Mat rv=new Mat(3,1,CvType.CV_64F), rotation=new Mat();
            try {
                rv.put(0,0,pose.rotationVector);
                Calib3d.Rodrigues(rv,rotation);
                double[] r=new double[9];rotation.get(0,0,r);
                double[] p=new double[3], inverse=new double[9];
                for(int i=0;i<3;i++){
                    for(int j=0;j<3;j++){
                        inverse[i*3+j]=r[j*3+i];
                        p[i]-=r[j*3+i]*pose.translation[j];
                    }
                }
                // OpenCV camera axes (right, down, forward) to ARCore
                // camera axes (right, up, backward).
                for(int i=0;i<3;i++){
                    inverse[i*3+1]*=-1;
                    inverse[i*3+2]*=-1;
                }
                return new Estimate(p,inverse,pose.inliers,pose.rmsPixels);
            }finally{rv.release();rotation.release();}
        }
    }
    @Override public void close(){features.close();}
}
