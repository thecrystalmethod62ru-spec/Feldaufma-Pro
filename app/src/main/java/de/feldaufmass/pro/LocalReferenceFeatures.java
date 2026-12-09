package de.feldaufmass.pro;

import android.media.Image;
import com.google.ar.core.Frame;
import com.google.ar.core.CameraIntrinsics;
import org.opencv.core.*;
import org.opencv.features2d.ORB;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Experimental image features in native camera pixel coordinates. */
final class LocalReferenceFeatures implements AutoCloseable {
    private final ORB orb=ORB.create(1800);
    private byte[] luminance;
    static final class Sample implements AutoCloseable {
        final Mat descriptors, intrinsics;
        final List<Point> pixels;
        final long timestamp;
        Sample(Mat d,Mat k,List<Point> p,long time){
            descriptors=d;intrinsics=k;pixels=p;timestamp=time;
        }
        @Override public void close(){descriptors.release();intrinsics.release();}
    }
    Sample capture(Frame frame) throws com.google.ar.core.exceptions.NotYetAvailableException {
        try(Image image=frame.acquireCameraImage()){
            int w=image.getWidth(),h=image.getHeight();
            Image.Plane plane=image.getPlanes()[0];
            ByteBuffer source=plane.getBuffer().duplicate();
            int base=source.position(),stride=plane.getRowStride(),step=plane.getPixelStride();
            if(w<=0||h<=0||stride<=0||step<=0||
               (long)base+(long)(h-1)*stride+(long)(w-1)*step>=source.limit())
                throw new IllegalStateException("Ungültiges Kamerabild");
            if(Math.abs(image.getTimestamp()-frame.getTimestamp())>50_000_000L)
                throw new com.google.ar.core.exceptions.NotYetAvailableException();
            int length=Math.multiplyExact(w,h);
            if(luminance==null||luminance.length!=length)luminance=new byte[length];
            byte[] data=luminance;
            for(int y=0;y<h;y++){
                if(step==1){source.position(base+y*stride);source.get(data,y*w,w);}
                else for(int x=0;x<w;x++)data[y*w+x]=source.get(base+y*stride+x*step);
            }
            Mat gray=new Mat(h,w,CvType.CV_8UC1),mask=new Mat(),descriptors=new Mat();
            MatOfKeyPoint keypoints=new MatOfKeyPoint();
            Mat k=Mat.eye(3,3,CvType.CV_64F);
            boolean success=false;
            try{
                gray.put(0,0,data);
                // Adapt detection only: preserve the ORB descriptor convention of older maps.
                int min=255,max=0;
                for(int i=0;i<data.length;i+=257){
                    int value=data[i]&255;
                    min=Math.min(min,value);max=Math.max(max,value);
                }
                orb.setFastThreshold(Math.max(8,Math.min(20,(max-min)/8)));
                orb.detectAndCompute(gray,mask,keypoints,descriptors);
                CameraIntrinsics ci=frame.getCamera().getImageIntrinsics();
                int[] dimensions=ci.getImageDimensions();
                if(dimensions[0]!=w||dimensions[1]!=h)throw new IllegalStateException("Camera intrinsics mismatch");
                float[] f=ci.getFocalLength(),c=ci.getPrincipalPoint();
                if(!Float.isFinite(f[0])||!Float.isFinite(f[1])||f[0]<=0||f[1]<=0||
                   !Float.isFinite(c[0])||!Float.isFinite(c[1]))
                    throw new IllegalStateException("Ungültige Kamerakalibrierung");
                k.put(0,0,(double)f[0]);k.put(1,1,(double)f[1]);
                k.put(0,2,(double)c[0]);k.put(1,2,(double)c[1]);
                List<Point> pixels=new ArrayList<>();
                for(KeyPoint point:keypoints.toArray())pixels.add(point.pt);
                Sample sample=new Sample(descriptors,k,pixels,image.getTimestamp());
                success=true;return sample;
            }finally{
                gray.release();mask.release();keypoints.release();
                if(!success){descriptors.release();k.release();}
            }
        }
    }
    @Override public void close(){orb.clear();}
}
