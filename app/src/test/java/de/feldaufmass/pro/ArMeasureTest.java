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
    @Test public void helperAndObjectConversionPreservesCoordinates() {
        ArMeasure m=new ArMeasure();
        ArMeasure.Point a=new ArMeasure.Point(0,0,0), b=new ArMeasure.Point(3,2,4);
        m.add(a,true);m.addHelper(b,true);
        assertEquals(0,m.horizontalLength(),1e-9);
        assertTrue(m.convertPoint(ArMeasure.PointType.HILFSPUNKT,0,ArMeasure.PointType.OBJEKTPUNKT,0));
        assertSame(b,m.objects().get(0));
        assertTrue(m.convertPoint(ArMeasure.PointType.OBJEKTPUNKT,0,ArMeasure.PointType.TRASSENPUNKT,1));
        assertEquals(5,m.horizontalLength(),1e-9);
        assertTrue(m.undo());assertSame(b,m.objects().get(0));
        assertTrue(m.redo());assertSame(b,m.points().get(1));
    }
    @Test public void namesAndDeletionAreReversible() {
        ArMeasure m=new ArMeasure();ArMeasure.Point p=new ArMeasure.Point(1,2,3);
        m.addHelper(p,true);
        assertTrue(m.rename(ArMeasure.PointType.HILFSPUNKT,0,"Bordstein"));
        assertTrue(m.removePoint(ArMeasure.PointType.HILFSPUNKT,0));
        assertTrue(m.undo());assertEquals("Bordstein",m.name(p,"H1"));
        assertTrue(m.undo());assertEquals("H1",m.name(p,"H1"));
        assertTrue(m.redo());assertEquals("Bordstein",m.name(p,"H1"));
    }
    @Test public void calibrationDoesNotChangeRawCoordinates() {
        ArMeasure m=new ArMeasure();m.add(new ArMeasure.Point(0,0,0),true);
        ArMeasure.Point p=new ArMeasure.Point(3,2,4);m.add(p,true);
        m.setControl(5,5.1);
        assertEquals(5.1,m.correctedHorizontalLength(),1e-9);
        assertEquals(5,m.horizontalLength(),1e-9);assertSame(p,m.points().get(1));
        assertTrue(m.undo());assertEquals(5,m.correctedHorizontalLength(),1e-9);
        assertTrue(m.redo());assertEquals(5.1,m.correctedHorizontalLength(),1e-9);
        m.reset();assertEquals(1,m.scale(),1e-9);assertFalse(m.undo());
    }
    @Test public void projectSectionUpdatePreservesRouteAndUndoRedo() throws Exception {
        ArMeasure m=new ArMeasure();
        m.add(new ArMeasure.Point(0,0,0),true);
        m.add(new ArMeasure.Point(3,0,0),true);
        m.add(new ArMeasure.Point(6,0,0),true);
        java.util.List<ArMeasure.Point> original=m.points();
        m.routeWidths.add(.4);m.routeWidths.add(.5);
        m.routeDepths.add(1.0);m.routeDepths.add(1.1);
        org.json.JSONObject profile=new org.json.JSONObject().put("width",.8).put("depth",1.3);
        m.applyProjectSection(1,profile,"Pflaster",.1,.1);
        assertEquals(.4,m.routeWidths.get(0),1e-9);
        assertEquals(.8,m.routeWidths.get(1),1e-9);
        assertEquals(1.3,m.routeDepths.get(1),1e-9);
        assertEquals("Pflaster",m.segmentSurface(1,"Unbekannt"));
        assertArrayEquals(new double[]{.1,.1},m.segmentCut(1,0,0),1e-9);
        assertEquals(original,m.points());assertEquals(6,m.horizontalLength(),1e-9);
        assertTrue(m.undo());assertEquals(.5,m.routeWidths.get(1),1e-9);
        assertEquals(1.1,m.routeDepths.get(1),1e-9);
        assertNull(m.segmentProfile(1));assertEquals("Unbekannt",m.segmentSurface(1,"Unbekannt"));
        assertEquals(original,m.points());
        assertTrue(m.redo());assertEquals(.8,m.routeWidths.get(1),1e-9);
        assertEquals("Pflaster",m.segmentSurface(1,"Unbekannt"));assertEquals(original,m.points());
        try { m.applyProjectSection(1,profile,"Pflaster",-1,.1);fail("Invalid cut accepted"); }
        catch(IllegalArgumentException expected){}
        assertEquals(.8,m.routeWidths.get(1),1e-9);
    }
    @Test public void emptyUtilityDraftDoesNotRequireSpatialRegistration() throws Exception {
        ArMeasure m=new ArMeasure();
        String id=m.createUtility("Kabel","test","Testkabel");
        assertTrue(m.hasObservations());
        assertFalse(m.hasSpatialObservations());
        ArMeasure restored=new ArMeasure();
        restored.restoreDraft(m.draft());
        assertFalse(restored.isInterrupted());
        assertEquals(id,restored.utilities().get(0).id);
        assertTrue(restored.appendUtilityPoint(id,new ArMeasure.Point(1,2,3)));
        assertTrue(restored.hasSpatialObservations());
        ArMeasure measured=new ArMeasure();
        measured.restoreDraft(restored.draft());
        assertTrue(measured.isInterrupted());
        assertTrue(measured.hasSpatialObservations());
    }
    @Test public void utilityDraftUndoRedoPreservesSpatialRegistration() throws Exception {
        ArMeasure m=new ArMeasure();
        String id=m.createUtility("Kabel","test","Testkabel");
        assertTrue(m.appendUtilityPoint(id,new ArMeasure.Point(1,2,3)));
        assertTrue(m.undo());
        assertTrue(m.hasObservations());
        assertFalse(m.hasSpatialObservations());
        ArMeasure restored=new ArMeasure();
        restored.restoreDraft(m.draft());
        assertFalse(restored.isInterrupted());
        assertEquals(id,restored.utilities().get(0).id);
        assertTrue(m.redo());
        assertTrue(m.hasSpatialObservations());
        restored.restoreDraft(m.draft());
        assertTrue(restored.isInterrupted());
        assertFalse(restored.appendUtilityPoint(id,new ArMeasure.Point(4,5,6)));
    }
    @Test public void helperAndRouteDraftsRequireSpatialRegistration() throws Exception {
        ArMeasure m=new ArMeasure();
        m.addHelper(new ArMeasure.Point(1,2,3),true);
        assertTrue(m.hasSpatialObservations());
        ArMeasure restored=new ArMeasure();
        restored.restoreDraft(m.draft());
        assertTrue(restored.isInterrupted());
        m.reset();
        m.add(new ArMeasure.Point(4,5,6),true);
        restored.restoreDraft(m.draft());
        assertTrue(restored.isInterrupted());
        assertEquals(1,restored.points().size());
        try { restored.add(new ArMeasure.Point(7,8,9),true); fail("Unregistered route accepted a point"); }
        catch(IllegalStateException expected) {}
    }
}
