package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArViewDensityPolicyTest {
    private static float[] pose(float x,double yaw){
        double half=Math.toRadians(yaw)/2;
        return new float[]{x,0,0,0,(float)Math.sin(half),0,(float)Math.cos(half)};
    }
    @Test public void sparseCellsDoNotSuppressAdditionalViews(){
        ArViewDensityPolicy p=new ArViewDensityPolicy();
        for(int i=0;i<11;i++)p.remember(pose(.01f*i,i));
        assertFalse(p.redundant(pose(.15f,8)));
    }
    @Test public void denseCellRejectsSimilarButRetainsNewDirectionsAndLocations(){
        ArViewDensityPolicy p=new ArViewDensityPolicy();
        for(int i=0;i<12;i++)p.remember(pose(.01f*i,i));
        assertTrue(p.redundant(pose(.15f,18)));
        assertFalse(p.redundant(pose(.15f,90)));
        assertFalse(p.redundant(pose(.3f,18)));
        assertFalse(p.redundant(pose(5000,18)));
        p.remember(pose(.15f,90));
        assertTrue(p.redundant(pose(.2f,95)));
    }
}
