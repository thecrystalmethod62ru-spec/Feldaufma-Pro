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
    String diagnostic="";

    static LocalReferenceLandmarks capture(Frame frame, LocalReferenceFeatures.Sample sample) {
        LocalReferenceLandmarks result=new LocalReferenceLandmarks();
        if(frame.getCamera().getTrackingState()!=TrackingState.TRACKING ||
           Math.abs(sample.timestamp-frame.getTimestamp())>50_000_000L) return result;
        double fx=sample.intrinsics.get(0,0)[0],fy=sample.intrinsics.get(1,1)[0];
        double cx=sample.intrinsics.get(0,2)[0],cy=sample.intrinsics.get(1,2)[0];
        com.google.ar.core.Pose inverse=frame.getCamera().getPose().inverse();
        boolean[] used=new boolean[sample.pixels.size()];
        try(PointCloud cloud=frame.acquirePointCloud()){
            // A stale point cloud cannot safely be associated with the current image.
            long age=frame.getTimestamp()-cloud.getTimestamp();
            result.diagnostic="ORB "+sample.pixels.size()+" · Cloud Δ "+(age/1_000_000)+" ms";
            if(Math.abs(age)>200_000_000L) return result;
            FloatBuffer b=cloud.getPoints();
            int total=b.remaining()/4, eligible=0, lowConfidence=0, badDepth=0, invalid=0;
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
                int best=-1;double distance=16;
                for(int i=0;i<sample.pixels.size();i++){
                    if(used[i])continue;
                    Point pixel=sample.pixels.get(i);
                    double d=(pixel.x-u)*(pixel.x-u)+(pixel.y-v)*(pixel.y-v);
                    if(d<distance){distance=d;best=i;}
                }
                if(best<0)continue;
                used[best]=true;
                Mat row=sample.descriptors.row(best);
                try{result.descriptors.push_back(row);}finally{row.release();}
                result.points.add(new Point3(x,y,z));
            }
            if(result.points.isEmpty()){
                // Experimental fallback: associate image features with tracked planes only.
                float[] image=new float[2], view=new float[2];
                for(int i=0;i<sample.pixels.size() && result.points.size()<120;i+=8){
                    Point pixel=sample.pixels.get(i);
                    image[0]=(float)pixel.x;image[1]=(float)pixel.y;
                    frame.transformCoordinates2d(com.google.ar.core.Coordinates2d.IMAGE_PIXELS,image,com.google.ar.core.Coordinates2d.VIEW,view);
                    for(com.google.ar.core.HitResult hit:frame.hitTest(view[0],view[1])){
                        if(!(hit.getTrackable() instanceof com.google.ar.core.Plane))continue;
                        com.google.ar.core.Plane plane=(com.google.ar.core.Plane)hit.getTrackable();
                        if(plane.getTrackingState()!=TrackingState.TRACKING || !plane.isPoseInPolygon(hit.getHitPose()) || hit.getDistance()<0.2f || hit.getDistance()>8f)continue;
                        float[] p=hit.getHitPose().getTranslation();
                        Mat row=sample.descriptors.row(i);
                        try{result.descriptors.push_back(row);}finally{row.release();}
                        result.points.add(new Point3(p[0],p[1],p[2]));break;
                    }
                }
                result.diagnostic+=" · Plane-Fallback";
            }
            result.diagnostic+=" · Cloud "+total+" · Konf.max "+maxConfidence+" · Konf.verworfen "+lowConfidence+" · Tiefe verworfen "+badDepth+" · ungültig "+invalid+" · gültig "+eligible+" · Treffer "+result.points.size();
            return result;
        }catch(RuntimeException e){result.close();throw e;}
    }
    @Override public void close(){descriptors.release();points.clear();}
}
