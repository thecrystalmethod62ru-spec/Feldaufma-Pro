package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArAimFilterTest {
    private static final long BASE=1_000_000_000L, STEP=50_000_000L;
    private static ArMeasure.Point point(double x){return new ArMeasure.Point(x,1,2);}
    private static void add(ArAimFilter filter,double... xs){
        for(int i=0;i<xs.length;i++)filter.add(BASE+i*STEP,point(xs[i]));
    }
    @Test public void reducedQualityPermitsModerateJitterWithoutChangingStrictTarget(){
        ArAimFilter f=new ArAimFilter();
        add(f,-.045,.045,-.045,.045);
        assertNull(f.stable());
        assertNotNull(f.acceptable());assertEquals(0,f.acceptable().x,1e-9);
        assertSame(f.acceptable(),f.acceptable());
        assertTrue(ArAimFilter.matches(point(.06),f.acceptable(),ArAimFilter.ACCEPTABLE_SPREAD_M));
        assertFalse(ArAimFilter.matches(point(.08),f.acceptable(),ArAimFilter.ACCEPTABLE_SPREAD_M));
    }
    @Test public void reducedQualityStillRejectsCompetingSurfacesAndLatestOutlier(){
        ArAimFilter f=new ArAimFilter();
        add(f,0,.2,0,.2,0,.2);
        assertNull(f.acceptable());
        f.clear();add(f,-.045,.045,-.045,.045);
        assertNotNull(f.acceptable());
        f.add(BASE+4*STEP,point(.2));assertNull(f.acceptable());
        f.clear();assertNull(f.acceptable());
    }
    @Test public void reducedQualityDoesNotWaiveDwellOrDuplicateRules(){
        ArAimFilter f=new ArAimFilter();
        for(int i=0;i<4;i++)f.add(BASE+i*20_000_000L,point(i%2==0?-.045:.045));
        assertNull(f.acceptable());
        f.clear();add(f,-.045,.045,-.045,.045);
        f.add(BASE+3*STEP,point(.2));assertNull(f.acceptable());
    }
    @Test public void strictTargetHasPriority(){
        ArAimFilter f=new ArAimFilter();add(f,0,.005,-.005,.004);
        assertSame(f.stable(),f.acceptable());
    }
    @Test public void stableJitterAndCachedResult(){
        ArAimFilter f=new ArAimFilter();
        add(f,0,.005,-.005,.004);
        assertTrue(f.ready());
        ArMeasure.Point p=f.stable();
        assertNotNull(p);assertEquals(.001,p.x,1e-9);assertSame(p,f.stable());
    }
    @Test public void oldOutlierCanBeRejectedButLatestMustAgree(){
        ArAimFilter f=new ArAimFilter();
        add(f,0,.2,.001,-.001,0);
        assertNotNull(f.stable());assertEquals(0,f.stable().x,1e-9);
        f.add(BASE+5*STEP,point(.2));assertNull(f.stable());
    }
    @Test public void competingSurfacesAreRejected(){
        ArAimFilter f=new ArAimFilter();
        add(f,0,.2,0,.2,0,.2);
        assertTrue(f.ready());assertNull(f.stable());
    }
    @Test public void repeatedFramesDoNotCount(){
        ArAimFilter f=new ArAimFilter();
        for(int i=0;i<20;i++)f.add(BASE,point(0));
        assertFalse(f.ready());assertNull(f.stable());
    }
    @Test public void stallsRewindsAndInvalidSamplesClearHistory(){
        ArAimFilter f=new ArAimFilter();add(f,0,0,0,0);
        assertNotNull(f.stable());
        f.add(BASE+600_000_000L,point(1));assertNull(f.stable());
        f.add(BASE,point(2));assertNull(f.stable());
        f.add(0,point(0));assertTrue(f.isEmpty());
        add(f,0,0,0,0);f.add(BASE+4*STEP,null);assertTrue(f.isEmpty());
    }
    @Test public void oldSamplesExpireAndNewTargetCanStabilize(){
        ArAimFilter f=new ArAimFilter();add(f,0,0,0,0);
        for(int i=4;i<12;i++)f.add(BASE+i*STEP,point(1));
        assertNotNull(f.stable());assertEquals(1,f.stable().x,1e-9);
        f.clear();assertNull(f.stable());
    }
    @Test public void finalHitMustMatchStableTargetInThreeDimensions(){
        ArMeasure.Point target=point(0);
        assertTrue(ArAimFilter.matches(point(.03),target));
        assertFalse(ArAimFilter.matches(point(.04),target));
        assertFalse(ArAimFilter.matches(new ArMeasure.Point(.025,1.025,2.025),target));
        assertFalse(ArAimFilter.matches(null,target));
    }
    @Test public void rejectedEarlyObservationCannotEstablishReadiness(){
        ArAimFilter f=new ArAimFilter();
        f.add(BASE,point(.2));
        for(int i=0;i<4;i++)f.add(BASE+100_000_000L+i*20_000_000L,point(0));
        assertTrue(f.ready());assertNull(f.stable());
        f.add(BASE+250_000_000L,point(0));
        assertNotNull(f.stable());
    }
    @Test public void nonFiniteCoordinatesAreRejectedBeforeEnteringFilter(){
        for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY}){
            try{
                point(invalid);
                fail("Non-finite measurement point must be rejected");
            }catch(IllegalArgumentException expected){
                // ArMeasure.Point enforces the finite-coordinate invariant.
            }
        }
        ArAimFilter f=new ArAimFilter();add(f,0,0,0,0);
        assertNotNull(f.stable());
        // The observation boundary represents an invalid hit as null.
        f.add(BASE+4*STEP,null);
        assertTrue(f.isEmpty());assertNull(f.stable());
    }
    @Test public void contradictoryDuplicateFrameInvalidatesReadyTarget(){
        ArAimFilter f=new ArAimFilter();add(f,0,0,0,0);
        ArMeasure.Point stable=f.stable();
        assertNotNull(stable);
        f.add(BASE+3*STEP,point(.001));
        assertSame(stable,f.stable());
        f.add(BASE+3*STEP,point(.2));
        assertTrue(f.isEmpty());assertNull(f.stable());
    }
    @Test public void latestHitMustMatchReturnedMeanNotOnlyMedian(){
        ArAimFilter f=new ArAimFilter();
        add(f,-.034,-.034,0,0,.034);
        assertTrue(f.ready());assertNull(f.stable());
    }
}
