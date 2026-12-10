package de.feldaufmass.pro;

import java.util.Arrays;
import java.util.List;
import org.opencv.core.Point;

/** Bounded angular capture radius in native camera coordinates. */
final class LocalReferencePixelIndex {
    private final int columns,rows;
    private final double radius;
    static double captureRadius(double fx,double fy){
        double focal=Math.min(fx,fy);
        if(!Double.isFinite(focal)||focal<=0)return 4;
        return Math.max(4,Math.min(12,4*focal/438.0));
    }
    private final int[] heads,next;
    private final List<Point> pixels;

    LocalReferencePixelIndex(List<Point> pixels,int width,int height){
        this(pixels,width,height,4);
    }
    LocalReferencePixelIndex(List<Point> pixels,int width,int height,double radius){
        this.pixels=pixels;
        this.radius=Math.max(4,Math.min(12,Double.isFinite(radius)?radius:4));
        columns=(width+7)/8;
        rows=(height+7)/8;
        heads=new int[columns*rows];
        next=new int[pixels.size()];
        Arrays.fill(heads,-1);
        for(int i=pixels.size()-1;i>=0;i--){
            Point p=pixels.get(i);
            if(!(p.x>=0&&p.x<width&&p.y>=0&&p.y<height))continue;
            int cell=(int)p.y/8*columns+(int)p.x/8;
            next[i]=heads[cell];
            heads[cell]=i;
        }
    }

    /** Keep the closest actual cloud projection for each ORB keypoint,
     * independent of the order in which ARCore returns cloud points. */
    static final class ClosestProjection {
        final double[] errors;
        final org.opencv.core.Point3[] points;
        ClosestProjection(int size){
            errors=new double[size];Arrays.fill(errors,Double.POSITIVE_INFINITY);
            points=new org.opencv.core.Point3[size];
        }
        void offer(int index,double distance,org.opencv.core.Point3 point){
            if(distance<errors[index]){errors[index]=distance;points[index]=point;}
        }
    }

    int nearest(double u,double v,boolean[] used){
        if(!Double.isFinite(u)||!Double.isFinite(v))return -1;
        double distance=radius*radius;
        int best=-1;
        int left=Math.max(0,(int)Math.floor((u-radius)/8));
        int right=Math.min(columns-1,(int)Math.floor((u+radius)/8));
        int top=Math.max(0,(int)Math.floor((v-radius)/8));
        int bottom=Math.min(rows-1,(int)Math.floor((v+radius)/8));
        for(int y=top;y<=bottom;y++)for(int x=left;x<=right;x++){
            for(int i=heads[y*columns+x];i>=0;i=next[i]){
                if(used!=null&&used[i])continue;
                Point p=pixels.get(i);
                double dx=p.x-u,dy=p.y-v,d=dx*dx+dy*dy;
                if(d<distance||(d==distance&&i<best)){distance=d;best=i;}
            }
        }
        return best;
    }
}
