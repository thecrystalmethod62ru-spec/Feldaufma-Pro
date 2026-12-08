package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArAreaDraftTest {
    @Test public void closedAreaRestoresWithoutChangingRoute() throws Exception {
        ArMeasure measure=new ArMeasure();
        measure.add(new ArMeasure.Point(0,0,0,"route-1"),true);
        measure.add(new ArMeasure.Point(3,0,0,"route-2"),true);
        measure.areaCorners.add(new ArMeasure.Point(0,0,0,"area-1"));
        measure.areaCorners.add(new ArMeasure.Point(2,0,0,"area-2"));
        measure.areaCorners.add(new ArMeasure.Point(2,0,1,"area-3"));
        measure.areaCorners.add(new ArMeasure.Point(0,0,1,"area-4"));
        measure.areaClosed=true;
        ArMeasure restored=new ArMeasure();
        restored.restoreDraft(measure.draft());
        assertTrue(restored.areaClosed);
        assertEquals(4,restored.areaCorners.size());
        assertEquals("area-3",restored.areaCorners.get(2).id);
        assertEquals(2,restored.points().size());
        assertEquals(3,restored.horizontalLength(),1e-9);
        assertEquals(2,ArArea.compute(restored.areaCorners,restored.scale())[0],1e-9);
        assertTrue(restored.isInterrupted());
        restored.registrationConfirmed();
        assertTrue(restored.areaClosed);
        assertEquals(4,restored.areaCorners.size());
    }

    @Test public void unfinishedAreaIsRetainedAndResetClearsIt() throws Exception {
        ArMeasure measure=new ArMeasure();
        measure.areaCorners.add(new ArMeasure.Point(1,0,2,"area-1"));
        assertTrue(measure.hasObservations());
        ArMeasure restored=new ArMeasure();
        restored.restoreDraft(measure.draft());
        assertFalse(restored.areaClosed);
        assertEquals(1,restored.areaCorners.size());
        restored.reset();
        assertFalse(restored.hasObservations());
        assertFalse(restored.areaClosed);
    }

    @Test public void oldDraftWithoutAreaStillLoads() throws Exception {
        ArMeasure measure=new ArMeasure();
        measure.add(new ArMeasure.Point(0,0,0,"route-1"),true);
        ArMeasure restored=new ArMeasure();
        restored.restoreDraft(measure.draft());
        assertTrue(restored.areaCorners.isEmpty());
        assertFalse(restored.areaClosed);
        assertEquals(1,restored.points().size());
    }
}
