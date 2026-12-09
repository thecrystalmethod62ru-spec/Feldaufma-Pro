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
    private final LocalReferenceTrace trace;
    LocalReferenceTrace trace(){return trace;}
    LocalReferenceRecovery(Context context) {
        this(context,new LocalReferenceStore(context));
    }
    LocalReferenceRecovery(Context context,String projectId){
        this(context,new LocalReferenceStore(context,projectId));
    }
    private LocalReferenceRecovery(Context context,LocalReferenceStore referenceStore){
        store=referenceStore;
        features=new LocalReferenceFeatures();
        trace=new LocalReferenceTrace(context);
    }
    private LocalReferenceLandmarks pending;
    private com.google.ar.core.Pose lastPose;
    private int views;
    private final java.util.HashMap<String,java.util.ArrayList<Integer>> spatialIndex=new java.util.HashMap<>();
    private static String cell(long x,long y,long z){return x+":"+y+":"+z;}
    private boolean duplicate(Point3 p,byte[] descriptor){
        long x=(long)Math.floor(p.x/0.04),y=(long)Math.floor(p.y/0.04),z=(long)Math.floor(p.z/0.04);
        byte[] old=new byte[32];
        for(int a=-1;a<=1;a++)for(int b=-1;b<=1;b++)for(int c=-1;c<=1;c++){
            java.util.ArrayList<Integer> ids=spatialIndex.get(cell(x+a,y+b,z+c));
            if(ids==null)continue;
            for(int i:ids){Point3 q=pending.points.get(i);double dx=p.x-q.x,dy=p.y-q.y,dz=p.z-q.z;
                if(dx*dx+dy*dy+dz*dz>0.0016)continue;
                pending.descriptors.get(i,0,old);int distance=0;
                for(int k=0;k<32;k++)distance+=Integer.bitCount((old[k]^descriptor[k])&255);
                if(distance<=32)return true;
            }
        }
        return false;
    }
    private String captureDiagnostic="Kamera bereit";
    String captureDiagnostic(){return captureDiagnostic;}
    void cancelCapture(){if(pending!=null)pending.close();pending=null;spatialIndex.clear();lastPose=null;views=0;captureDiagnostic="Kamera bereit";}
    int views(){return views;}
    int landmarks(){return pending==null?0:pending.points.size();}
    boolean hasNewView(Frame frame,com.google.ar.core.Pose worldToReference){
        if(lastPose==null)return true;
        com.google.ar.core.Pose pose=frame.getCamera().getPose();if(worldToReference!=null)pose=worldToReference.compose(pose);
        float[] a=lastPose.getRotationQuaternion(),b=pose.getRotationQuaternion();
        double dot=Math.abs(a[0]*b[0]+a[1]*b[1]+a[2]*b[2]+a[3]*b[3]);
        double dx=pose.tx()-lastPose.tx(),dy=pose.ty()-lastPose.ty(),dz=pose.tz()-lastPose.tz();
        return dx*dx+dy*dy+dz*dz>=0.0144||2*Math.acos(Math.min(1,dot))>=Math.toRadians(12);
    }
    boolean collect(Frame frame) throws Exception {return collect(frame,null);}
    boolean collect(Frame frame, com.google.ar.core.Pose worldToReference) throws Exception {
        com.google.ar.core.Pose pose=frame.getCamera().getPose();
        if(worldToReference!=null)pose=worldToReference.compose(pose);
        if(lastPose!=null){
            float[] a=lastPose.getRotationQuaternion(),b=pose.getRotationQuaternion();
            double dot=Math.abs(a[0]*b[0]+a[1]*b[1]+a[2]*b[2]+a[3]*b[3]);
            double dx=pose.tx()-lastPose.tx(),dy=pose.ty()-lastPose.ty(),dz=pose.tz()-lastPose.tz();
            if(dx*dx+dy*dy+dz*dz<0.0144 && 2*Math.acos(Math.min(1,dot))<Math.toRadians(12)){
                captureDiagnostic="Anderen Blickwinkel aufnehmen – seitlich bewegen";return false;
            }
        }
        try(LocalReferenceFeatures.Sample sample=features.capture(frame);
            LocalReferenceLandmarks map=LocalReferenceLandmarks.capture(frame,sample)){
            if(map.points.size()<12){
                captureDiagnostic="Nur "+map.points.size()+"/12 3D-Merkmale · ORB "+sample.pixels.size()+" – "+(sample.pixels.size()<12?"strukturierte Fläche anvisieren":"langsam bewegen, Oberfläche erfassen");return false;
            }
            if(pending!=null && pending.points.size()>=6000){
                captureDiagnostic="Referenzspeicher voll – Referenz speichern";return false;
            }
            int before=landmarks();
            if(pending==null)pending=new LocalReferenceLandmarks();
            for(int i=0;i<map.points.size()&&pending.points.size()<6000;i++){
                Point3 p=map.points.get(i);
                if(worldToReference!=null){
                    float[] local=worldToReference.transformPoint(new float[]{(float)p.x,(float)p.y,(float)p.z});
                    p=new Point3(local[0],local[1],local[2]);
                }
                byte[] descriptor=new byte[32];map.descriptors.get(i,0,descriptor);
                if(duplicate(p,descriptor))continue;
                Mat row=map.descriptors.row(i);
                try{pending.descriptors.push_back(row);}finally{row.release();}
                int index=pending.points.size();
                pending.points.add(p);
                spatialIndex.computeIfAbsent(cell((long)Math.floor(p.x/0.04),(long)Math.floor(p.y/0.04),(long)Math.floor(p.z/0.04)),k->new java.util.ArrayList<>()).add(index);
            }
            int added=landmarks()-before;
            if(added==0){captureDiagnostic="Keine neuen Merkmale – anderen Bereich erfassen";return false;}
            captureDiagnostic="Blickwinkel akzeptiert · "+added+" neue 3D-Merkmale";
            lastPose=pose;views++;return true;
        }
    }
    int finishCapture() throws Exception {return finishCapture(null);}
    int finishCapture(java.util.List<float[]> route) throws Exception {
        if(views<3||landmarks()<36)throw new IllegalStateException("Mindestens 3 Blickwinkel erforderlich – alte Referenz bleibt erhalten");
        int n=landmarks();store.save(pending,route);cancelCapture();return n;
    }
    private void markKnown(LocalReferenceLandmarks known,boolean[] redundant){
        byte[] descriptor=new byte[32],old=new byte[32];
        for(int j=0;j<known.points.size();j++){
            Point3 p=known.points.get(j);long x=(long)Math.floor(p.x/0.04),y=(long)Math.floor(p.y/0.04),z=(long)Math.floor(p.z/0.04);
            known.descriptors.get(j,0,descriptor);
            for(int a=-1;a<=1;a++)for(int b=-1;b<=1;b++)for(int c=-1;c<=1;c++){
                java.util.ArrayList<Integer> ids=spatialIndex.get(cell(x+a,y+b,z+c));if(ids==null)continue;
                for(int i:ids){if(redundant[i])continue;Point3 q=pending.points.get(i);double dx=p.x-q.x,dy=p.y-q.y,dz=p.z-q.z;
                    if(dx*dx+dy*dy+dz*dz>0.0016)continue;
                    pending.descriptors.get(i,0,old);int distance=0;for(int k=0;k<32;k++)distance+=Integer.bitCount((old[k]^descriptor[k])&255);
                    if(distance<=32)redundant[i]=true;
                }
            }
        }
    }
    // Append a separately validated capture without changing the original reference.
    int finishSupplement() throws Exception {
        if(views<3||landmarks()<36)throw new IllegalStateException("Weitere Blickwinkel erforderlich");
        String fingerprint=store.fingerprint();
        boolean[] redundant=new boolean[landmarks()];
        try(LocalReferenceLandmarks base=store.load()){markKnown(base,redundant);}
        int index=0;
        while(store.supplement(fingerprint,index).exists()){
            try(LocalReferenceLandmarks known=store.supplement(fingerprint,index).load()){markKnown(known,redundant);}
            if(index==Integer.MAX_VALUE)throw new java.io.IOException("Referenzspeicher voll");
            index++;
        }
        int novel=0;for(boolean duplicate:redundant)if(!duplicate)novel++;
        // Keep a complete independently recoverable segment only if it adds useful coverage.
        if(novel<36||novel<landmarks()*0.20){cancelCapture();return 0;}
        int n=landmarks();
        store.supplement(fingerprint,index).save(pending);
        cancelCapture();return n;
    }
    static final class Estimate {
        final double[] cameraPosition;
        final double[] cameraToProjectRotation;
        final int inliers, matches;
        final double rmsPixels;
        Estimate(double[] p,double[] r,int n,int matches,double rms){
            cameraPosition=p;cameraToProjectRotation=r;inliers=n;this.matches=matches;rmsPixels=rms;
        }
    }
    // Convert the OpenCV camera estimate into a rigid project-to-live transform.
    static com.google.ar.core.Pose projectToLive(com.google.ar.core.Pose camera, Estimate estimate){
        if(camera==null||estimate==null)return null;
        double[] r=estimate.cameraToProjectRotation,p=estimate.cameraPosition;
        if(r.length!=9||p.length!=3)return null;
        for(double v:r)if(!Double.isFinite(v))return null;
        for(double v:p)if(!Double.isFinite(v))return null;
        // Quaternion of the camera-to-project rotation (row-major).
        double x,y,z,w,scale,trace=r[0]+r[4]+r[8];
        if(trace>0){scale=2*Math.sqrt(trace+1);w=scale/4;x=(r[7]-r[5])/scale;y=(r[2]-r[6])/scale;z=(r[3]-r[1])/scale;}
        else if(r[0]>r[4]&&r[0]>r[8]){scale=2*Math.sqrt(1+r[0]-r[4]-r[8]);w=(r[7]-r[5])/scale;x=scale/4;y=(r[1]+r[3])/scale;z=(r[2]+r[6])/scale;}
        else if(r[4]>r[8]){scale=2*Math.sqrt(1+r[4]-r[0]-r[8]);w=(r[2]-r[6])/scale;x=(r[1]+r[3])/scale;y=scale/4;z=(r[5]+r[7])/scale;}
        else{scale=2*Math.sqrt(1+r[8]-r[0]-r[4]);w=(r[3]-r[1])/scale;x=(r[2]+r[6])/scale;y=(r[5]+r[7])/scale;z=scale/4;}
        double norm=Math.sqrt(x*x+y*y+z*z+w*w);
        if(!Double.isFinite(norm)||norm<1e-8)return null;
        float[] position={(float)p[0],(float)p[1],(float)p[2]};
        for(float v:position)if(!Float.isFinite(v))return null;
        com.google.ar.core.Pose cameraInProject=new com.google.ar.core.Pose(position,
            new float[]{(float)(x/norm),(float)(y/norm),(float)(z/norm),(float)(w/norm)});
        return camera.compose(cameraInProject.inverse());
    }
    boolean agreesWithBase(Frame frame,com.google.ar.core.Pose liveToProject) throws Exception {
        if(liveToProject==null||!hasNewView(frame,liveToProject))return false;
        Estimate estimate=recoverFrom(frame,store);
        if(estimate==null||estimate.inliers<25||estimate.matches<25||estimate.inliers<0.6*estimate.matches||!Double.isFinite(estimate.rmsPixels)||estimate.rmsPixels>2.5)return false;
        com.google.ar.core.Pose camera=frame.getCamera().getPose();
        com.google.ar.core.Pose expected=liveToProject.compose(camera);
        com.google.ar.core.Pose candidate=projectToLive(camera,estimate);
        if(candidate==null)return false;
        com.google.ar.core.Pose actual=candidate.inverse().compose(camera);
        double dx=actual.tx()-expected.tx(),dy=actual.ty()-expected.ty(),dz=actual.tz()-expected.tz();
        float[] a=actual.getRotationQuaternion(),b=expected.getRotationQuaternion();
        double dot=Math.abs(a[0]*b[0]+a[1]*b[1]+a[2]*b[2]+a[3]*b[3]);
        return dx*dx+dy*dy+dz*dz<=0.0025 && 2*Math.acos(Math.min(1,dot))<=Math.toRadians(2);
    }
    private int nextSegmentSearch;
    private String searchFingerprint;
    Estimate recover(Frame frame) throws Exception {
        Estimate base=recoverFrom(frame,store);
        if(base!=null)return base;
        String fingerprint=store.fingerprint();
        if(!fingerprint.equals(searchFingerprint)){searchFingerprint=fingerprint;nextSegmentSearch=0;}
        // Bound work per frame; rotate through segments on successive attempts.
        for(int attempt=0;attempt<2;attempt++){
            LocalReferenceStore segment=store.supplement(fingerprint,nextSegmentSearch);
            if(!segment.exists()){nextSegmentSearch=0;break;}
            nextSegmentSearch++;
            try{Estimate candidate=recoverFrom(frame,segment);if(candidate!=null&&candidate.inliers>=25&&candidate.inliers>=0.6*candidate.matches&&Double.isFinite(candidate.rmsPixels)&&candidate.rmsPixels<=2.5){nextSegmentSearch--;return candidate;}}catch(java.io.IOException ignored){}
        }
        return null;
    }
    private Estimate recoverFrom(Frame frame,LocalReferenceStore source) throws Exception {
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING)return null;
        try(LocalReferenceLandmarks map=source.load();
            LocalReferenceFeatures.Sample sample=features.capture(frame)){
            LocalReferenceExperiment.Result pose=LocalReferenceExperiment.solve(
                map.descriptors,map.points,sample.descriptors,sample.pixels,sample.intrinsics);
            trace.record(map,sample,frame.getCamera().getPose(),pose,LocalReferenceExperiment.diagnostic());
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
                return new Estimate(p,inverse,pose.inliers,pose.matches,pose.rmsPixels);
            }finally{rv.release();rotation.release();}
        }
    }
    @Override public void close(){cancelCapture();features.close();}
}
