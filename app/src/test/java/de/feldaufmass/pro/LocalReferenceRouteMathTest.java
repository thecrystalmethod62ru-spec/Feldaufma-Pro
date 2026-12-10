package de.feldaufmass.pro;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class LocalReferenceRouteMathTest {
    private static final double[] I={1,0,0,0,1,0,0,0,1}, ZERO={0,0,0};
    private static float[] p(float x,float y,float z){return new float[]{x,y,z};}
    @Test public void appendKeepsSavedAndJournalCoordinatesExact(){
        List<float[]> saved=Arrays.asList(p(1,2,3));
        List<float[]> journal=Arrays.asList(p(1,2,3),p(4,5,6));
        List<float[]> local=Arrays.asList(p(100,100,100),p(200,200,200),p(2,3,4));
        double[] r={0,0,-1,0,1,0,1,0,0};
        ArrayList<float[]> out=LocalReferenceRouteMath.append(saved,journal,local,new double[]{10,20,30},r);
        assertArrayEquals(saved.get(0),out.get(0),0f);
        assertArrayEquals(journal.get(1),out.get(1),0f);
        assertArrayEquals(p(6,23,32),out.get(2),0f);
        out.get(0)[0]=99;
        assertEquals(1,saved.get(0)[0],0f);
    }
    @Test public void noJournalUsesSavedPrefix(){
        List<float[]> saved=Arrays.asList(p(1,2,3));
        List<float[]> local=Arrays.asList(p(100,100,100),p(2,3,4));
        List<float[]> out=LocalReferenceRouteMath.append(saved,null,local,ZERO,I);
        assertArrayEquals(p(1,2,3),out.get(0),0f);
        assertArrayEquals(p(2,3,4),out.get(1),0f);
    }
    @Test(expected=IllegalArgumentException.class) public void conflictingJournalRejected(){
        LocalReferenceRouteMath.append(Arrays.asList(p(1,0,0)),Arrays.asList(p(2,0,0)),Arrays.asList(p(0,0,0)),ZERO,I);
    }
    @Test(expected=IllegalArgumentException.class) public void nonFiniteNewPointRejected(){
        LocalReferenceRouteMath.append(Collections.emptyList(),null,Arrays.asList(p(Float.NaN,0,0)),ZERO,I);
    }
    @Test public void longRouteRejectsAngularDriftAtEndpoint(){
        double a=Math.toRadians(1),c=Math.cos(a),s=Math.sin(a);
        double[] r={c,0,s,0,1,0,-s,0,c};
        float[] pivot=p(10,0,20);
        double shift=LocalReferenceRouteMath.maxShift(Arrays.asList(pivot,p(60,0,20)),pivot,ZERO,I,ZERO,r);
        assertEquals(100*Math.sin(a/2),shift,1e-8);
        assertTrue(shift>.05);
    }
    @Test public void orbBudgetFollowsActualCpuResolution(){
        assertEquals(1800,LocalReferenceFeatures.featureBudget(640,480));
        assertEquals(3000,LocalReferenceFeatures.featureBudget(1280,720));
        assertEquals(4500,LocalReferenceFeatures.featureBudget(1920,1080));
        assertEquals(4500,LocalReferenceFeatures.featureBudget(1080,1920));
        assertEquals(4500,LocalReferenceFeatures.featureBudget(3840,2160));
        assertEquals(1800,LocalReferenceFeatures.featureBudget(0,1080));
    }
    @Test public void reprojectionBudgetPreservesOriginalAngularTolerance(){
        assertEquals(1,LocalReferenceExperiment.reprojectionScale(438,438),0);
        assertEquals(2,LocalReferenceExperiment.reprojectionScale(876,876),0);
        assertEquals(3,LocalReferenceExperiment.reprojectionScale(1314,1314),0);
        assertEquals(3,LocalReferenceExperiment.reprojectionScale(2000,2000),0);
        assertEquals(1,LocalReferenceExperiment.reprojectionScale(Double.NaN,438),0);
    }
    @Test public void marginalRansacRequiresExtraConfirmation(){
        assertEquals(4,LocalReferenceRouteMath.requiredFrames(15,35));
        assertEquals(3,LocalReferenceRouteMath.requiredFrames(18,35));
        assertEquals(0,LocalReferenceRouteMath.requiredFrames(14,35));
        assertEquals(0,LocalReferenceRouteMath.requiredFrames(15,40));
        assertEquals(0,LocalReferenceRouteMath.requiredFrames(20,19));
    }
    @Test public void translationAndUnchangedAlignment(){
        List<float[]> route=Arrays.asList(p(10,2,3),p(20,3,4));
        assertEquals(0,LocalReferenceRouteMath.maxShift(route,route.get(0),ZERO,I,ZERO,I),0);
        assertEquals(.03,LocalReferenceRouteMath.maxShift(route,route.get(0),ZERO,I,new double[]{0,.03,0},I),1e-9);
    }

    @Test public void repeatedRestorationAndAppendNeverMovesPreviouslySavedPoints(){
        List<float[]> saved=new ArrayList<>();
        saved.add(p(0,0,0));
        List<float[]> expected=new ArrayList<>();
        expected.add(p(0,0,0));
        double[] quarterTurn={0,0,-1,0,1,0,1,0,0};
        for(int cycle=1;cycle<=90;cycle++){
            // Alternate two independently restored camera frames.
            double[] rotation=cycle%2==0?I:quarterTurn;
            double[] origin={cycle*3,2,-cycle*2};
            List<float[]> local=new ArrayList<>();
            for(int i=0;i<saved.size();i++)local.add(p(-999,999,-999));
            local.add(p(2,1,4));
            expected.add(cycle%2==0?p(cycle*3+2,3,-cycle*2+4):p(cycle*3-4,3,-cycle*2+2));
            List<float[]> restored=LocalReferenceRouteMath.append(saved,null,local,origin,rotation);
            assertEquals(expected.size(),restored.size());
            for(int i=0;i<expected.size();i++)assertArrayEquals("cycle "+cycle+" point "+i,expected.get(i),restored.get(i),0f);
            // Replaying the same journal must not re-transform its coordinates.
            List<float[]> replay=LocalReferenceRouteMath.append(saved,restored,local,new double[]{100,200,300},I);
            for(int i=0;i<restored.size();i++)assertArrayEquals(restored.get(i),replay.get(i),0f);
            saved=replay;
        }
    }

    @Test public void smallAngularErrorIsVisibleOnKilometreRoute(){
        double a=Math.toRadians(0.01),c=Math.cos(a),s=Math.sin(a);
        double[] rotation={c,0,s,0,1,0,-s,0,c};
        float[] pivot=p(0,0,0);
        for(float length:new float[]{10,100,300,1000,5000}){
            double shift=LocalReferenceRouteMath.maxShift(Arrays.asList(pivot,p(length,0,0)),pivot,ZERO,I,ZERO,rotation);
            assertEquals(2*length*Math.sin(a/2),shift,1e-8);
            assertEquals(length>=300,shift>0.05);
        }
    }
}
