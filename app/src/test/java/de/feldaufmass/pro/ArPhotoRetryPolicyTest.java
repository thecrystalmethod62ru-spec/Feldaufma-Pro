package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArPhotoRetryPolicyTest {
    private final LocalReferencePhotoIndex.Signature a=new LocalReferencePhotoIndex.Signature(0x123456789abcdef0L,0xfedcba9876543210L,100);
    private final LocalReferencePhotoIndex.Signature b=new LocalReferencePhotoIndex.Signature(~a.horizontal,~a.vertical,100);
    @Test public void repeatedMissIsDeferredButNewViewAndRevisionAreAllowed(){
        ArPhotoRetryPolicy p=new ArPhotoRetryPolicy();
        assertTrue(p.allow(1000,1,a));
        p.observe(1000,1,a,LocalReferencePhotoIndex.Status.NO_MATCH);
        assertFalse(p.allow(4999,1,a));
        assertTrue(p.allow(5000,1,a));
        assertTrue(p.allow(2000,1,b));
        assertTrue(p.allow(2000,2,a));
    }
    @Test public void ambiguousAppearanceDoesNotBlockIndexProgressOrReset(){
        ArPhotoRetryPolicy p=new ArPhotoRetryPolicy();
        p.observe(1000,1,a,LocalReferencePhotoIndex.Status.AMBIGUOUS);
        assertFalse(p.allow(2000,1,a));
        p.observe(2000,1,b,LocalReferencePhotoIndex.Status.INDEX_LOADING);
        assertTrue(p.allow(2001,1,a));
        p.observe(3000,1,a,LocalReferencePhotoIndex.Status.AMBIGUOUS);
        p.reset();
        assertTrue(p.allow(3001,1,a));
    }
    @Test public void actualCameraMotionAllowsRetryEvenWithIdenticalAppearance(){
        ArPhotoRetryPolicy p=new ArPhotoRetryPolicy();
        float[] position={0,0,0},q={0,0,0,1};
        p.observe(1000,1,a,LocalReferencePhotoIndex.Status.NO_MATCH,position,q);
        assertFalse(p.allow(2000,1,a,new float[]{.10f,0,0},q));
        assertTrue(p.allow(2000,1,a,new float[]{.25f,0,0},q));
        assertFalse(p.allow(2000,1,a,position,new float[]{0,0,0,-1}));
        double angle=Math.toRadians(15)/2;
        assertTrue(p.allow(2000,1,a,position,new float[]{0,(float)Math.sin(angle),0,(float)Math.cos(angle)}));
        assertFalse(p.allow(2000,1,a,new float[]{Float.NaN,0,0},new float[4]));
        position[0]=10;
        assertFalse(p.allow(2000,1,a,new float[]{0,0,0},q));
    }
    @Test public void rejectedPhotoGeometryDoesNotBlockNewViewsOrChangedMaps(){
        ArPhotoRetryPolicy p=new ArPhotoRetryPolicy();
        float[] position={0,0,0},rotation={0,0,0,1};
        p.observe(1000,1,a,LocalReferencePhotoIndex.Status.MATCH,position,rotation);
        assertTrue(p.allow(1100,1,a,position,rotation));
        p.geometryRejected(1100,1,a,position,rotation);
        assertFalse(p.allow(5099,1,a,position,rotation));
        assertTrue(p.allow(5100,1,a,position,rotation));
        assertTrue(p.allow(1200,1,a,new float[]{.30f,0,0},rotation));
        assertTrue(p.allow(1200,2,a,position,rotation));
        assertTrue(p.allow(1200,1,b,position,rotation));
        p.observe(1300,1,a,LocalReferencePhotoIndex.Status.MATCH,position,rotation);
        assertTrue(p.allow(1301,1,a,position,rotation));
    }
}
