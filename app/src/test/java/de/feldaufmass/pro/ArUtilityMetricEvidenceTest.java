package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;

public class ArUtilityMetricEvidenceTest {
    private double[][] arc(double diameter,double degrees){
        double[][] p=new double[12][3];
        for(int i=0;i<p.length;i++){
            double a=Math.toRadians(degrees*i/(p.length-1));
            p[i]=new double[]{2+diameter/2*Math.cos(a),-1+diameter/2*Math.sin(a),.3};
        }
        return p;
    }
    @Test public void fitsMetricCircleAndPreservesCatalogAmbiguity(){
        ArUtilityMetricEvidence.Estimate e=ArUtilityMetricEvidence.fit(arc(.16,180),new double[]{0,0,1},2);
        assertNotNull(e);assertEquals(160,e.outerMm,.001);
        assertEquals(Arrays.asList(160),ArUtilityMetricEvidence.candidateDiameters(e,"Gas|PE 100|SDR 11|140"));
        e=ArUtilityMetricEvidence.fit(arc(.16,180),new double[]{0,0,1},12);
        assertNotNull(e);
        assertTrue(ArUtilityMetricEvidence.candidateDiameters(e,null).containsAll(Arrays.asList(140,160,180)));
    }
    @Test public void rejectsShortArcAndUncertainOrMixedEvidence(){
        assertNull(ArUtilityMetricEvidence.fit(arc(.16,40),new double[]{0,0,1},2));
        assertNull(ArUtilityMetricEvidence.fit(arc(.16,180),new double[]{0,0,0},2));
        assertNull(ArUtilityMetricEvidence.fit(arc(.16,180),new double[]{0,0,1},Double.NaN));
        assertNull(ArUtilityMetricEvidence.fit(arc(.16,180),new double[]{0,0,1},50));
        double[][] mixed=arc(.16,180);mixed[0][2]+=.2;
        assertNull(ArUtilityMetricEvidence.fit(mixed,new double[]{0,0,1},2));
    }
    @Test public void rejectsRepeatedPatchesAndLargeInternalGaps(){
        double[][] repeated=new double[12][3];
        for(int i=0;i<repeated.length;i++){
            double angle=Math.toRadians(90*(i/4));
            repeated[i]=new double[]{.08*Math.cos(angle),.08*Math.sin(angle),0};
        }
        assertNull(ArUtilityMetricEvidence.fit(repeated,new double[]{0,0,1},2));
        double[][] sparse=new double[12][3];
        for(int i=0;i<sparse.length;i++){
            double angle=Math.toRadians(i<6?i*8:140+(i-6)*8);
            sparse[i]=new double[]{.08*Math.cos(angle),.08*Math.sin(angle),0};
        }
        assertNull(ArUtilityMetricEvidence.fit(sparse,new double[]{0,0,1},2));
    }
    @Test public void rejectsStaleCatalogConfirmationAndMalformedEstimate(){
        ArUtilityMetricEvidence.Estimate e=ArUtilityMetricEvidence.fit(arc(.16,180),new double[]{0,0,1},2);
        assertNotNull(e);
        assertTrue(ArUtilityMetricEvidence.candidateDiameters(e,null).contains(160));
        assertTrue(ArUtilityMetricEvidence.candidateDiameters(e,"Gas|unknown|SDR 11|140").isEmpty());
        assertTrue(ArUtilityMetricEvidence.candidateDiameters(e,"").isEmpty());
        double[][] invalid={{160,0,Double.POSITIVE_INFINITY,180},{160,0,-1,180},
                {160,0,80,180},{160,Double.NaN,4,180},{160,0,4,90},
                {160,0,4,Double.NaN},{Double.NaN,0,4,180}};
        for(double[] v:invalid){
            assertTrue(ArUtilityMetricEvidence.candidateDiameters(
                    new ArUtilityMetricEvidence.Estimate(v[0],v[1],v[2],v[3]),null).isEmpty());
        }
    }
    @Test public void crossSectionsKeepAmbiguousSizesAndRejectContradictions(){
        ArUtilityMetricEvidence.Estimate narrow=ArUtilityMetricEvidence.fit(arc(.16,180),new double[]{0,0,1},2);
        ArUtilityMetricEvidence.Estimate broad=ArUtilityMetricEvidence.fit(arc(.16,180),new double[]{0,0,1},12);
        ArUtilityMetricEvidence.Estimate different=ArUtilityMetricEvidence.fit(arc(.14,180),new double[]{0,0,1},2);
        assertNotNull(narrow);assertNotNull(broad);assertNotNull(different);
        assertEquals(Arrays.asList(160),ArUtilityMetricEvidence.candidateDiametersAcrossSections(
                Arrays.asList(narrow,narrow),null));
        assertTrue(ArUtilityMetricEvidence.candidateDiametersAcrossSections(
                Arrays.asList(narrow,broad),null).containsAll(Arrays.asList(140,160,180)));
        assertTrue(ArUtilityMetricEvidence.candidateDiametersAcrossSections(
                Arrays.asList(narrow,different),null).isEmpty());
        assertTrue(ArUtilityMetricEvidence.candidateDiametersAcrossSections(
                Arrays.asList(narrow,null),null).isEmpty());
        assertTrue(ArUtilityMetricEvidence.candidateDiametersAcrossSections(
                Arrays.asList(narrow),null).isEmpty());
        assertTrue(ArUtilityMetricEvidence.candidateDiametersAcrossSections(
                Arrays.asList(narrow,broad),"Gas|unknown|SDR 11|140").isEmpty());
    }
    @Test public void fitsRotatedAxisAndRejectsOutlier(){
        double[][] points=arc(.14,200);
        for(double[] p:points){double y=p[1];p[1]=p[2];p[2]=y;}
        ArUtilityMetricEvidence.Estimate e=ArUtilityMetricEvidence.fit(points,new double[]{0,1,0},2);
        assertNotNull(e);assertEquals(140,e.outerMm,.001);
        points[5][0]+=.04;
        assertNull(ArUtilityMetricEvidence.fit(points,new double[]{0,1,0},2));
    }
}
