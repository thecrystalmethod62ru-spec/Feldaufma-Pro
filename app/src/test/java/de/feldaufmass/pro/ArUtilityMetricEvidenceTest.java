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
    @Test public void fitsRotatedAxisAndRejectsOutlier(){
        double[][] points=arc(.14,200);
        for(double[] p:points){double y=p[1];p[1]=p[2];p[2]=y;}
        ArUtilityMetricEvidence.Estimate e=ArUtilityMetricEvidence.fit(points,new double[]{0,1,0},2);
        assertNotNull(e);assertEquals(140,e.outerMm,.001);
        points[5][0]+=.04;
        assertNull(ArUtilityMetricEvidence.fit(points,new double[]{0,1,0},2));
    }
}
