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
    static final int MAX_FEATURES=4500;
    private final ORB orb=ORB.create(1800);
    private int activeFeatureBudget=1800;
    // Keep the proven VGA path unchanged. More high-resolution features
    // are candidates only; all correspondence and metric gates remain intact.
    static int featureBudget(int width,int height){
        if(width<=0||height<=0)return 1800;
        long pixels=(long)width*height;
        if(pixels>=1920L*1080)return MAX_FEATURES;
        if(pixels>=1280L*720)return 3000;
        return 1800;
    }
    private byte[] luminance;
    // The engine has a single owner at any instant. Reuse image-sized
    // scratch storage, never the descriptors or intrinsics owned by a Sample.
    private final Mat grayScratch=new Mat(),maskScratch=new Mat();
    private final MatOfKeyPoint keypointScratch=new MatOfKeyPoint();
    private boolean closed;
    private void releaseScratch(){
        grayScratch.release();maskScratch.release();keypointScratch.release();
    }
    static final class Sample implements AutoCloseable {
        final Mat descriptors, intrinsics;
        final List<Point> pixels;
        final long timestamp;
        final String scanHint;
        Sample(Mat d,Mat k,List<Point> p,long time){this(d,k,p,time,"");}
        Sample(Mat d,Mat k,List<Point> p,long time,String hint){
            descriptors=d;intrinsics=k;pixels=p;timestamp=time;scanHint=hint;
        }
        @Override public void close(){descriptors.release();intrinsics.release();}
    }
    // Detached image data: no ARCore Frame, Image or Camera object escapes
    // the render thread. ORB extraction can run on a worker.
    static final class ImageData {
        final byte[] pixels;final int width,height;
        final float fx,fy,cx,cy;final long timestamp;
        ImageData(byte[] pixels,int width,int height,float fx,float fy,float cx,float cy,long timestamp){
            this.pixels=pixels;this.width=width;this.height=height;
            this.fx=fx;this.fy=fy;this.cx=cx;this.cy=cy;this.timestamp=timestamp;
        }
    }
    static ImageData snapshot(Frame frame) throws com.google.ar.core.exceptions.NotYetAvailableException {
        return snapshot(frame,null);
    }
    private static ImageData snapshot(Frame frame,byte[] reusable) throws com.google.ar.core.exceptions.NotYetAvailableException {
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
            CameraIntrinsics ci=frame.getCamera().getImageIntrinsics();
            int[] dimensions=ci.getImageDimensions();
            if(dimensions[0]!=w||dimensions[1]!=h)throw new IllegalStateException("Camera intrinsics mismatch");
            float[] f=ci.getFocalLength(),c=ci.getPrincipalPoint();
            if(!Float.isFinite(f[0])||!Float.isFinite(f[1])||f[0]<=0||f[1]<=0||
               !Float.isFinite(c[0])||!Float.isFinite(c[1]))
                throw new IllegalStateException("Ungültige Kamerakalibrierung");
            int length=Math.multiplyExact(w,h);
            byte[] data=reusable!=null&&reusable.length==length?reusable:new byte[length];
            for(int y=0;y<h;y++){
                if(step==1){source.position(base+y*stride);source.get(data,y*w,w);}
                else for(int x=0;x<w;x++)data[y*w+x]=source.get(base+y*stride+x*step);
            }
            return new ImageData(data,w,h,f[0],f[1],c[0],c[1],image.getTimestamp());
        }
    }
    synchronized Sample capture(Frame frame) throws com.google.ar.core.exceptions.NotYetAvailableException {
        if(closed)throw new IllegalStateException("OpenCV feature engine closed");
        ImageData image=snapshot(frame,luminance);luminance=image.pixels;
        return extract(image);
    }
    // Cheap bounded luminance sampling. Advisory only; cannot establish pose quality.
    static String scanHint(byte[] data,int width,int height){
        if(data==null||width<=0||height<=0||(long)width*height!=data.length)return "";
        int[] hist=new int[256];int n=0;
        int dx=Math.max(1,width/32),dy=Math.max(1,height/24);
        for(int y=0;y<height;y+=dy)for(int x=0;x<width;x+=dx){
            hist[data[y*width+x]&255]++;n++;
        }
        int dark=0,bright=0;
        for(int i=0;i<256;i++){if(i<=32)dark+=hist[i];if(i>=240)bright+=hist[i];}
        if(dark>=.8*n)return "Mehr Licht oder hellere Struktur anvisieren";
        if(bright>=.8*n)return "Blendung vermeiden – Blickwinkel ändern";
        int lo=0,hi=255,total=0;
        while(lo<255&&(total+=hist[lo])<.1*n)lo++;
        total=0;
        while(hi>0&&(total+=hist[hi])<.1*n)hi--;
        if(hi-lo<24)return "Kontrastreiche, feste Struktur anvisieren";
        // Compare local edge energy with the brightness variation over a
        // wider neighbourhood. Smooth scenes are ambiguous, so this is
        // deliberately a suggestion, not a blur classifier or rejection gate.
        int radius=Math.max(2,Math.min(8,Math.min(width,height)/64));
        long fine=0,coarse=0;int samples=0;
        for(int y=radius;y<height-radius;y+=dy)for(int x=radius;x<width-radius;x+=dx){
            int i=y*width+x;
            fine+=Math.abs((data[i+1]&255)-(data[i-1]&255))
                +Math.abs((data[i+width]&255)-(data[i-width]&255));
            coarse+=Math.abs((data[i+radius]&255)-(data[i-radius]&255))
                +Math.abs((data[i+radius*width]&255)-(data[i-radius*width]&255));
            samples++;
        }
        if(samples>=64&&coarse>=12L*samples&&fine*4<coarse)
            return "Kamera ruhig halten – Bild wirkt unscharf oder strukturarm";
        return "";
    }
    // Robust contrast estimate: a few saturated highlights or dark pixels
    // must not raise the detector threshold for the rest of the scene.
    // Only the ORB candidate detector changes; descriptors and pose gates do not.
    static int adaptiveFastThreshold(byte[] data,int width,int height){
        if(data==null||width<=0||height<=0||(long)width*height!=data.length)return 20;
        int[] hist=new int[256];int n=0;
        int cols=Math.min(32,width),rows=Math.min(24,height);
        for(int y=0;y<rows;y++)for(int x=0;x<cols;x++){
            int sx=(int)((2L*x+1)*width/(2L*cols));
            int sy=(int)((2L*y+1)*height/(2L*rows));
            hist[data[sy*width+sx]&255]++;n++;
        }
        int tail=Math.max(1,(n+9)/10),lo=0,hi=255,count=0;
        while(lo<255&&(count+=hist[lo])<tail)lo++;
        count=0;
        while(hi>0&&(count+=hist[hi])<tail)hi--;
        return Math.max(8,Math.min(20,(hi-lo)/8));
    }
    Sample extract(ImageData image){return extract(image,0);}
    // Explicit FAST override is used only by the opt-in shadow replay test.
    synchronized Sample extract(ImageData image,int fastOverride){
        if(closed)throw new IllegalStateException("OpenCV feature engine closed");
        byte[] data=image.pixels;
        Mat descriptors=new Mat();
        Mat k=Mat.eye(3,3,CvType.CV_64F);
        boolean success=false;
        try{
            grayScratch.create(image.height,image.width,CvType.CV_8UC1);
            grayScratch.put(0,0,data);

            int budget=featureBudget(image.width,image.height);
            if(activeFeatureBudget!=budget){orb.setMaxFeatures(budget);activeFeatureBudget=budget;}
            int adaptive=adaptiveFastThreshold(data,image.width,image.height);
            orb.setFastThreshold(fastOverride>0?Math.max(4,Math.min(20,fastOverride)):adaptive);
            orb.detectAndCompute(grayScratch,maskScratch,keypointScratch,descriptors);
            k.put(0,0,(double)image.fx);k.put(1,1,(double)image.fy);
            k.put(0,2,(double)image.cx);k.put(1,2,(double)image.cy);
            List<Point> pixels=new ArrayList<>();
            for(KeyPoint point:keypointScratch.toArray())pixels.add(point.pt);
            Sample sample=new Sample(descriptors,k,pixels,image.timestamp,scanHint(data,image.width,image.height));
            success=true;return sample;
        }finally{
            if(!success){descriptors.release();k.release();releaseScratch();}
        }
    }
    synchronized void trimScratch(){if(!closed){releaseScratch();luminance=null;}}
    @Override public synchronized void close(){
        if(closed)return;
        closed=true;luminance=null;
        releaseScratch();orb.clear();
    }
}
