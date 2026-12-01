package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArTrenchMathTest {
    @Test public void rectangularSection(){
        assertEquals(0.4,ArTrenchMath.area(new double[]{0,.4,.4,0},new double[]{0,0,-1,-1}),1e-9);
    }
    @Test public void slopedSection(){
        assertEquals(1.0,ArTrenchMath.area(new double[]{0,1.6,1.0,.6},new double[]{0,0,-1,-1}),1e-9);
    }
    @Test public void variableDepth(){
        assertEquals(6.0,ArTrenchMath.volume(10,.4,.8),1e-9);
    }
    @Test public void translatedCoordinates(){
        assertEquals(.4,ArTrenchMath.area(new double[]{100,100.4,100.4,100},new double[]{50,50,49,49}),1e-9);
    }
    @Test public void invalidGeometry(){
        assertTrue(Double.isNaN(ArTrenchMath.area(new double[]{0,1,1,0},new double[]{0,0,0,0})));
        assertTrue(Double.isNaN(ArTrenchMath.volume(-1,.4,.8)));
        assertTrue(Double.isNaN(ArTrenchMath.volume(1,Double.NaN,.8)));
    }
}
