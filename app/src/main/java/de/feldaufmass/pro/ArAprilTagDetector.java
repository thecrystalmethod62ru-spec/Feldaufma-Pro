package de.feldaufmass.pro;

import android.media.Image;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.opencv.android.OpenCVLoader;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.objdetect.ArucoDetector;
import org.opencv.objdetect.DetectorParameters;
import org.opencv.objdetect.Objdetect;

/** On-demand detector; input and output use camera image pixel coordinates. */
final class ArAprilTagDetector {
    static final class Detection {
        final int id;
        final double x,y;
        Detection(int id,double x,double y){this.id=id;this.x=x;this.y=y;}
    }
    private ArucoDetector detector;
    private boolean unavailable;
    boolean initialize(){
        if(detector!=null)return true;
        if(unavailable)return false;
        try{
            if(!OpenCVLoader.initLocal()){unavailable=true;return false;}
            DetectorParameters parameters=new DetectorParameters();
            parameters.set_cornerRefinementMethod(Objdetect.CORNER_REFINE_SUBPIX);
            detector=new ArucoDetector(Objdetect.getPredefinedDictionary(Objdetect.DICT_APRILTAG_36h11),parameters);
            return true;
        }catch(RuntimeException|LinkageError e){unavailable=true;return false;}
    }
    List<Detection> detect(Image image){
        List<Detection> result=new ArrayList<>();
        if(image==null||!initialize())return result;
        Mat gray=new Mat(),ids=new Mat();
        List<Mat> corners=new ArrayList<>();
        try{
            int width=image.getWidth(),height=image.getHeight();
            Image.Plane plane=image.getPlanes()[0];
            ByteBuffer buffer=plane.getBuffer().duplicate();
            int base=buffer.position(),rowStride=plane.getRowStride(),pixelStride=plane.getPixelStride();
            byte[] pixels=new byte[width*height];
            for(int y=0;y<height;y++)for(int x=0;x<width;x++)
                pixels[y*width+x]=buffer.get(base+y*rowStride+x*pixelStride);
            gray.create(height,width,CvType.CV_8UC1);
            gray.put(0,0,pixels);
            detector.detectMarkers(gray,corners,ids);
            for(int i=0;i<ids.rows()&&i<corners.size();i++){
                Mat c=corners.get(i);
                if(c.rows()!=1||c.cols()!=4)continue;
                double[] p=c.get(0,0),q=c.get(0,1),r=c.get(0,2),s=c.get(0,3);
                // The diagonal intersection gives the perspective-correct marker center.
                double ax=r[0]-p[0],ay=r[1]-p[1],bx=s[0]-q[0],by=s[1]-q[1];
                double det=ax*by-ay*bx;
                if(Math.abs(det)<1e-6)continue;
                double t=((q[0]-p[0])*by-(q[1]-p[1])*bx)/det;
                if(t<0||t>1)continue;
                int id=(int)ids.get(i,0)[0];
                if(id>=0&&id<=586)result.add(new Detection(id,p[0]+t*ax,p[1]+t*ay));
            }
            return result;
        }finally{
            gray.release();ids.release();for(Mat c:corners)c.release();
        }
    }
}
