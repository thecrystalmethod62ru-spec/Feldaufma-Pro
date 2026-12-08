package de.feldaufmass.pro;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class ArUtilityCoverageTest {
    private static double[] section(double from,double to){
        return new double[]{from,0,to,0,0.5};
    }

    @Test public void keepsBothUncoveredEnds(){
        List<double[]> result=ArUtilityCoverage.uncovered(0,0,10,0,Collections.singletonList(section(2,8)));
        assertEquals(2,result.size());
        assertArrayEquals(new double[]{0,0.2},result.get(0),1e-8);
        assertArrayEquals(new double[]{0.8,1},result.get(1),1e-8);
    }

    @Test public void mergesOverlappingAndAdjacentSections(){
        assertTrue(ArUtilityCoverage.uncovered(0,0,10,0,Arrays.asList(section(6,10),section(0,4),section(3,6))).isEmpty());
    }

    @Test public void leavesUnrelatedParallelLineVisible(){
        List<double[]> result=ArUtilityCoverage.uncovered(0,1,10,1,Collections.singletonList(section(0,10)));
        assertEquals(1,result.size());
        assertArrayEquals(new double[]{0,1},result.get(0),1e-8);
    }

    @Test public void handlesReversedAndRotatedGeometry(){
        assertArrayEquals(new double[]{0.2,0.8},ArUtilityCoverage.coveredInterval(10,0,0,0,section(2,8)),1e-8);
        assertArrayEquals(new double[]{0.2,0.8},ArUtilityCoverage.coveredInterval(0,0,0,10,new double[]{0,8,0,2,0.5}),1e-8);
    }

    @Test public void rejectsInvalidSectionWithoutHidingMeasuredLine(){
        List<double[]> result=ArUtilityCoverage.uncovered(0,0,10,0,Arrays.asList(null,new double[]{0,0},new double[]{0,0,0,0,0.5},new double[]{0,0,10,0,Double.NaN}));
        assertEquals(1,result.size());
        assertArrayEquals(new double[]{0,1},result.get(0),1e-8);
    }
}
