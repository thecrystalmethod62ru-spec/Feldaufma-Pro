package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArUtilitySectionTest {
    @Test public void movedCableRetainsSectionPositionAfterReopening() throws Exception {
        ArMeasure m=new ArMeasure();
        ArMeasure.Point a=new ArMeasure.Point(0,0,0),b=new ArMeasure.Point(4,0,0),c=new ArMeasure.Point(8,0,0);
        m.add(a,true);m.add(b,true);m.add(c,true);
        String id=m.createUtility("Kabel","test","Kabel");
        m.appendUtilityPoint(id,new ArMeasure.Point(1,-0.5,0.02));
        m.appendUtilityPoint(id,new ArMeasure.Point(3,-0.5,0.02));
        assertTrue(m.offsetUtility(id,0,a.id,b.id,0.05,0.1));
        ArMeasure restored=new ArMeasure();
        restored.restoreDraft(new org.json.JSONObject(m.draft().toString()));
        ArMeasure.UtilityLine cable=restored.utilities().get(0);
        ArUtilitySection section=ArUtilitySection.project(restored.points().get(0),restored.points().get(1),cable,0.4,0.025,restored.scale());
        assertNotNull(section);
        assertEquals(id,cable.id);
        assertEquals(2,section.station,1e-9);
        assertEquals(0.07,section.offset,1e-9);
        assertEquals(-0.6,section.crown,1e-9);
        assertNull(ArUtilitySection.project(b,c,cable,0.4,0.025,1));
        assertNotNull(ArUtilitySection.project(a,b,cable,0.4,Double.NaN,1));
    }
}
