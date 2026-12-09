package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArEisProjectionCheckTest {
    private static float[] identity(){return new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};}
    private static float[] perspective(){return new float[]{1,0,0,0,0,1,0,0,0,0,-1,-1,0,0,-.1f,0};}
    @Test public void centeredAndOffCenterHits(){
        assertEquals(0,ArEisProjectionCheck.errorPixels(identity(),perspective(),0,0,-2,1000,800,500,400),1e-6);
        assertEquals(50,ArEisProjectionCheck.errorPixels(identity(),perspective(),.2f,0,-2,1000,800,500,400),1e-5);
        assertTrue(ArEisProjectionCheck.consistent(3,1000,800));
        assertFalse(ArEisProjectionCheck.consistent(5,1000,800));
    }
    @Test public void shiftedProjectionAndViewAreIncluded(){
        float[] p=perspective(),v=identity();
        p[8]=.1f;
        v[12]=.2f;
        assertEquals(0,ArEisProjectionCheck.errorPixels(v,p,0,0,-2,1000,800,500,400),1e-5);
        assertEquals(50,ArEisProjectionCheck.errorPixels(identity(),p,0,0,-2,1000,800,500,400),1e-5);
    }
    @Test public void invalidDepthAndViewportAreRejected(){
        assertFalse(ArEisProjectionCheck.consistent(ArEisProjectionCheck.errorPixels(identity(),perspective(),0,0,2,1000,800,500,400),1000,800));
        assertFalse(ArEisProjectionCheck.consistent(ArEisProjectionCheck.errorPixels(identity(),perspective(),0,0,-2,0,800,0,400),0,800));
        assertFalse(ArEisProjectionCheck.consistent(Double.NaN,1000,800));
    }
}
