package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArMeasureTest {
    @Test public void horizontalAndSpatialLengths() {
        ArMeasure m = new ArMeasure();
        ArMeasure.Point a = new ArMeasure.Point(0,0,0);
        ArMeasure.Point b = new ArMeasure.Point(3,12,4);
        m.add(a,true);
        m.add(b,true);
        m.add(new ArMeasure.Point(3,12,9),true);
        assertEquals(10,m.horizontalLength(),1e-9);
        assertEquals(18,m.spatialLength(),1e-9);
        assertEquals(12,a.elevationTo(b),1e-9);
        assertTrue(m.undo());
        assertEquals(5,m.horizontalLength(),1e-9);
    }
    @Test public void trackingLossRequiresReset() {
        ArMeasure m = new ArMeasure();
        ArMeasure.Point p = new ArMeasure.Point(0,0,0);
        m.add(p,true);
        m.trackingLost();
        assertTrue(m.isInterrupted());
        try { m.add(p,true); fail("Interrupted session accepted a point"); }
        catch (IllegalStateException expected) {}
        assertEquals(1,m.points().size());
        m.reset();
        m.add(p,true);
        assertFalse(m.isInterrupted());
    }
    @Test public void pausedTrackingRejectsPoint() {
        ArMeasure m = new ArMeasure();
        try { m.add(new ArMeasure.Point(0,0,0),false); fail(); }
        catch (IllegalStateException expected) {}
        assertTrue(m.points().isEmpty());
    }
    @Test public void controlScale() {
        assertEquals(1.02,ArMeasure.controlScale(50,51),1e-9);
    }
    @Test(expected=IllegalArgumentException.class)
    public void invalidControl() { ArMeasure.controlScale(0,10); }
    @Test(expected=IllegalArgumentException.class)
    public void invalidPoint() { new ArMeasure.Point(Double.NaN,0,0); }
}
