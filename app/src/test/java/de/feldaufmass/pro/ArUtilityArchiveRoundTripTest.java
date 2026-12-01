package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArUtilityArchiveRoundTripTest {
    @Test public void utilitiesAndBuriedFittingsSurviveRoundTrip() throws Exception {
        ArMeasure original=new ArMeasure();
        String pipe=original.createUtility("Rohr","test-pipe","Testrohr");
        String cable=original.createUtility("Kabel","test-cable","Testkabel");
        assertTrue(original.appendUtilityPoint(pipe,new ArMeasure.Point(0,-1.2,0)));
        assertTrue(original.appendUtilityPoint(pipe,new ArMeasure.Point(4,-1.2,0)));
        assertTrue(original.appendUtilityPoint(cable,new ArMeasure.Point(0,-1,0)));
        assertTrue(original.appendUtilityPoint(cable,new ArMeasure.Point(4,-1,0)));
        String fitting=original.addFitting(pipe,"test-fitting","Verbindung",ArMeasure.LocationQuality.VERMUTET,new ArMeasure.Point(2,-1.2,0),"Dokumentation");
        original.setControl(4,4.1);
        ArMeasure restored=new ArMeasure();
        restored.restoreDraft(new org.json.JSONObject(original.draft().toString()));
        assertTrue(restored.isInterrupted());
        assertEquals(2,restored.utilities().size());
        assertEquals(pipe,restored.utilities().get(0).id);
        assertEquals(cable,restored.utilities().get(1).id);
        assertEquals(original.utilities().get(0).vertices.get(0).id,restored.utilities().get(0).vertices.get(0).id);
        assertEquals(-1.2,restored.utilities().get(0).vertices.get(0).y,1e-9);
        assertEquals(-1,restored.utilities().get(1).vertices.get(0).y,1e-9);
        assertEquals(original.scale(),restored.scale(),1e-9);
        assertEquals(1,restored.fittings().size());
        ArMeasure.UtilityFitting f=restored.fittings().get(0);
        assertEquals(fitting,f.id);
        assertEquals(pipe,f.lineId);
        assertEquals(ArMeasure.LocationQuality.VERMUTET,f.quality);
        assertEquals("Dokumentation",f.source);
        assertEquals(original.fittings().get(0).position.id,f.position.id);
        assertFalse(restored.appendUtilityPoint(pipe,new ArMeasure.Point(5,-1.2,0)));
    }
}
