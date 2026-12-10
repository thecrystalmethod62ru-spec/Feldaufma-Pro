package de.feldaufmass.pro;

import com.google.ar.core.Frame;
import com.google.ar.core.PointCloud;
import com.google.ar.core.TrackingState;
import org.opencv.core.*;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

/** Sparse metric landmark capture for the isolated experiment only. */
final class LocalReferenceLandmarks implements AutoCloseable {
    final Mat descriptors=new Mat();
    final List<Point3> points=new ArrayList<>();
    // Capture-only association to the full ORB image. Never serialized.
    final List<Integer> sourcePixels=new ArrayList<>();
    // Camera poses in the canonical project frame: translation + quaternion.
    final List<float[]> viewpoints=new ArrayList<>();
    int seedCount;
    final List<Integer> anchorLevels=new ArrayList<>();
    int anchorLevel(int index){return index<anchorLevels.size()?anchorLevels.get(index):index<seedCount||seedCount==0?0:LocalReferenceSelection.UNKNOWN_LEVEL;}
    final List<LocalReferenceChainRisk> chainRisks=new ArrayList<>();
    LocalReferenceChainRisk chainRisk(int index){
        return index<chainRisks.size()?chainRisks.get(index):
            anchorLevel(index)==0?LocalReferenceChainRisk.SEED:LocalReferenceChainRisk.UNKNOWN;
    }
    final List<Integer> support=new ArrayList<>();
    int support(int index){return index<support.size()?support.get(index):1;}
    String diagnostic="";

    // Owned Java arrays and a copied Pose only; safe after the live Frame expires.
    static final class CloudData {
        final float[] points;
        final long age;
        final com.google.ar.core.Pose camera;
        CloudData(float[] points,long age,com.google.ar.core.Pose camera){
            this.points=points;this.age=age;this.camera=camera;
        }
    }
    static CloudData snapshotCloud(Frame frame,com.google.ar.core.Pose camera){
        try(PointCloud cloud=frame.acquirePointCloud()){
            long age=frame.getTimestamp()-cloud.getTimestamp();
            FloatBuffer source=cloud.getPoints();
            float[] points=new float[Math.abs(age)>200_000_000L?0:source.remaining()];
            if(points.length>0)source.get(points);
            return new CloudData(points,age,new com.google.ar.core.Pose(camera.getTranslation(),camera.getRotationQuaternion()));
        }
    }
    private static double captureRadius(LocalReferenceFeatures.Sample sample){
        return LocalReferencePixelIndex.captureRadius(sample.intrinsics.get(0,0)[0],sample.intrinsics.get(1,1)[0]);
    }
    static LocalReferenceLandmarks captureCloud(CloudData cloud,LocalReferenceFeatures.Sample sample,int width,int height){
        LocalReferenceLandmarks result=new LocalReferenceLandmarks();
        try{
            result.diagnostic="ORB "+sample.pixels.size()+" · Cloud Δ "+(cloud.age/1_000_000)+" ms";
            LocalReferencePixelIndex index=new LocalReferencePixelIndex(sample.pixels,width,height,captureRadius(sample));
            boolean[] used=new boolean[sample.pixels.size()];
            FloatBuffer points=Math.abs(cloud.age)>200_000_000L?FloatBuffer.allocate(0):FloatBuffer.wrap(cloud.points);
            matchCloud(result,sample,points,cloud.camera.inverse(),index,used);
            return result;
        }catch(RuntimeException e){result.close();throw e;}
    }
    private static void matchCloud(LocalReferenceLandmarks result,LocalReferenceFeatures.Sample sample,
            FloatBuffer b,com.google.ar.core.Pose inverse,LocalReferencePixelIndex index,boolean[] used){
        double fx=sample.intrinsics.get(0,0)[0],fy=sample.intrinsics.get(1,1)[0];
        double cx=sample.intrinsics.get(0,2)[0],cy=sample.intrinsics.get(1,2)[0];
        int total=b.remaining()/4, eligible=0, lowConfidence=0, badDepth=0, invalid=0;
        LocalReferencePixelIndex.ClosestProjection closest=
                new LocalReferencePixelIndex.ClosestProjection(sample.pixels.size());
            float maxConfidence=0;
            while(b.remaining()>=4){
                float x=b.get(),y=b.get(),z=b.get(),confidence=b.get();
                if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(z)||!Float.isFinite(confidence) ){invalid++;continue;}
                maxConfidence=Math.max(maxConfidence,confidence);
                if(confidence<0.5f){lowConfidence++;continue;}
                float[] p=inverse.transformPoint(new float[]{x,y,z});
                double depth=-p[2];
                if(depth<0.2||depth>8){badDepth++;continue;}
                eligible++;
                double u=fx*p[0]/depth+cx,v=-fy*p[1]/depth+cy;
                int best=index.nearest(u,v,null);
                if(best<0)continue;
                Point pixel=sample.pixels.get(best);
                double du=pixel.x-u,dv=pixel.y-v;
                closest.offer(best,du*du+dv*dv,new Point3(x,y,z));
            }
        for(int i=0;i<closest.points.length;i++){
            if(closest.points[i]==null)continue;
            used[i]=true;
            Mat row=sample.descriptors.row(i);
            try{result.descriptors.push_back(row);}finally{row.release();}
            result.points.add(closest.points[i]);result.sourcePixels.add(i);
        }

        result.diagnostic+=" · Radius "+String.format(java.util.Locale.GERMANY,"%.1f px",captureRadius(sample))+" · Cloud "+total+" · Konf.max "+maxConfidence+" · Konf.verworfen "+lowConfidence+" · Tiefe verworfen "+badDepth+" · ungültig "+invalid+" · gültig "+eligible+" · Treffer "+result.points.size();
    }

    static LocalReferenceLandmarks capture(Frame frame, LocalReferenceFeatures.Sample sample) {
        LocalReferenceLandmarks result=new LocalReferenceLandmarks();
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING ||
           Math.abs(sample.timestamp-frame.getTimestamp())>50_000_000L) return result;
        com.google.ar.core.Pose inverse=frame.getCamera().getPose().inverse();
        boolean[] used=new boolean[sample.pixels.size()];
        int[] dimensions=frame.getCamera().getImageIntrinsics().getImageDimensions();
        LocalReferencePixelIndex index=new LocalReferencePixelIndex(sample.pixels,dimensions[0],dimensions[1],captureRadius(sample));
        try(PointCloud cloud=frame.acquirePointCloud()){
            // A stale point cloud cannot safely be associated with the current image.
            long age=frame.getTimestamp()-cloud.getTimestamp();
            result.diagnostic="ORB "+sample.pixels.size()+" · Cloud Δ "+(age/1_000_000)+" ms";
            // A stale cloud must not prevent current-frame surface fallback.
            FloatBuffer b=Math.abs(age)>200_000_000L?FloatBuffer.allocate(0):cloud.getPoints();
            matchCloud(result,sample,b,inverse,index,used);
            int planeHits=0,depthHits=0;
            if(result.points.size()<12){
                // Fill sparse landmark maps using current metric surface hits.
                float[] image=new float[2], view=new float[2];
                for(int i=0;i<sample.pixels.size() && result.points.size()<120;i+=8){
                    if(used[i])continue;
                    Point pixel=sample.pixels.get(i);
                    image[0]=(float)pixel.x;image[1]=(float)pixel.y;
                    frame.transformCoordinates2d(com.google.ar.core.Coordinates2d.IMAGE_PIXELS,image,com.google.ar.core.Coordinates2d.VIEW,view);
                    for(com.google.ar.core.HitResult hit:frame.hitTest(view[0],view[1])){
                        com.google.ar.core.Trackable target=hit.getTrackable();
                        float distance=hit.getDistance();
                        if(target.getTrackingState()!=TrackingState.TRACKING||!Float.isFinite(distance)||distance<0.2f||distance>8f)continue;
                        boolean plane=target instanceof com.google.ar.core.Plane && ((com.google.ar.core.Plane)target).isPoseInPolygon(hit.getHitPose());
                        boolean depth=target instanceof com.google.ar.core.DepthPoint;
                        if(!plane&&!depth)continue;
                        float[] p=hit.getHitPose().getTranslation();
                        if(!Float.isFinite(p[0])||!Float.isFinite(p[1])||!Float.isFinite(p[2]))continue;
                        Mat row=sample.descriptors.row(i);
                        try{result.descriptors.push_back(row);}finally{row.release();}
                        result.points.add(new Point3(p[0],p[1],p[2]));result.sourcePixels.add(i);used[i]=true;
                        if(plane)planeHits++;else depthHits++;
                        break;
                    }
                }
                result.diagnostic+=" · Ebene "+planeHits+" · Tiefe "+depthHits;
            }
            result.diagnostic+=" · Treffer gesamt "+result.points.size();
            return result;
        }catch(RuntimeException e){result.close();throw e;}
    }
    @Override public void close(){
        descriptors.release();points.clear();sourcePixels.clear();viewpoints.clear();
        anchorLevels.clear();chainRisks.clear();support.clear();
    }
}
