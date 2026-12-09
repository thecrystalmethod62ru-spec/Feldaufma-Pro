package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import org.opencv.core.Point;
import static org.junit.Assert.assertEquals;

public class LocalReferencePixelIndexTest {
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
