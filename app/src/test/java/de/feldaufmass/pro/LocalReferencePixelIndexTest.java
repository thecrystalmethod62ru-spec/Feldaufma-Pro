package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import org.opencv.core.Point;
import static org.junit.Assert.assertEquals;

public class LocalReferencePixelIndexTest {
    @Test public void captureRadiusPreservesAngularToleranceAcrossResolutions(){
        assertEquals(4,LocalReferencePixelIndex.captureRadius(438,438),0);
        assertEquals(8,LocalReferencePixelIndex.captureRadius(876,876),0);
        assertEquals(12,LocalReferencePixelIndex.captureRadius(1314,1314),0);
        assertEquals(12,LocalReferencePixelIndex.captureRadius(2000,2000),0);
        assertEquals(4,LocalReferencePixelIndex.captureRadius(Double.NaN,438),0);
    }
    @Test public void fullHdRadiusSearchesAcrossMultipleGridCells(){
        List<Point> pixels=Arrays.asList(new Point(18,8),new Point(20,8),new Point(29,8));
        LocalReferencePixelIndex index=new LocalReferencePixelIndex(pixels,64,64,12);
        assertEquals(0,index.nearest(7,8,null));
        assertEquals(-1,index.nearest(5,8,null));
        assertEquals(-1,new LocalReferencePixelIndex(pixels,64,64).nearest(7,8,null));
    }
    @Test public void radiusAndTiesAcrossAdjacentCells(){
        List<Point> pixels=Arrays.asList(new Point(8,8),new Point(6,8));
        LocalReferencePixelIndex index=new LocalReferencePixelIndex(pixels,17,17);
        boolean[] used={false,false};
        assertEquals(0,index.nearest(7,8,used));
        used[0]=true;
        assertEquals(1,index.nearest(7,8,used));
        assertEquals(-1,index.nearest(2,8,used));
        assertEquals(-1,index.nearest(Double.NaN,8,used));
    }

    @Test public void nearestCloudProjectionWinsRegardlessOfArrivalOrder(){
        org.opencv.core.Point3 accurate=new org.opencv.core.Point3(1,2,3);
        org.opencv.core.Point3 lessAccurate=new org.opencv.core.Point3(4,5,6);
        for(boolean reverse:new boolean[]{false,true}){
            LocalReferencePixelIndex.ClosestProjection p=new LocalReferencePixelIndex.ClosestProjection(2);
            if(reverse){p.offer(0,1,accurate);p.offer(0,9,lessAccurate);}
            else{p.offer(0,9,lessAccurate);p.offer(0,1,accurate);}
            assertEquals(accurate,p.points[0]);assertEquals(1,p.errors[0],0);
            assertEquals(null,p.points[1]);
        }
    }
    @Test public void agreesWithExhaustiveSearch(){
        Random r=new Random(51);
        List<Point> pixels=new ArrayList<>();
        boolean[] used=new boolean[200];
        for(int i=0;i<used.length;i++){
            pixels.add(new Point(r.nextDouble()*81,r.nextDouble()*63));
            used[i]=r.nextBoolean();
        }
        LocalReferencePixelIndex index=new LocalReferencePixelIndex(pixels,81,63);
        for(int k=0;k<1000;k++){
            double u=r.nextDouble()*91-5,v=r.nextDouble()*73-5,distance=16;
            int expected=-1;
            for(int i=0;i<pixels.size();i++){
                double x=pixels.get(i).x-u,y=pixels.get(i).y-v,d=x*x+y*y;
                if(!used[i]&&d<distance){expected=i;distance=d;}
            }
            assertEquals(expected,index.nearest(u,v,used));
        }
    }
}
