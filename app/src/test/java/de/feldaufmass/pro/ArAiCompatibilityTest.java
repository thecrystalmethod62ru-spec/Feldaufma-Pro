package de.feldaufmass.pro;

import org.junit.Test;
import org.json.JSONObject;
import org.json.JSONArray;
import static org.junit.Assert.*;

public class ArAiCompatibilityTest {
    private static final String KEY="Gas|PE 100|SDR 11|140";
    private ArMeasure route(){
        ArMeasure m=new ArMeasure();
        m.add(new ArMeasure.Point(0,0,0),true);
        m.add(new ArMeasure.Point(3,0,0),true);
        m.add(new ArMeasure.Point(6,0,0),true);
        return m;
    }
    private String pipe(ArMeasure m){
        String id=m.createUtility("Rohr",KEY,"Gas");
        assertTrue(m.appendUtilityPoint(id,new ArMeasure.Point(0,-.5,.1)));
        assertTrue(m.appendUtilityPoint(id,new ArMeasure.Point(3,-.5,.1)));
        return id;
    }
    @Test public void profileCommandsRequireExplicitCoordinates(){
        for(String text:new String[]{null,"","10 cm","Achsoffset 10, Bettung 15","Achsoffset 10 cm, Bettung -1 cm","Achsoffset 101 m, Bettung 1 m","Achsoffset 10 oder 20 cm, Bettung 15 cm","Achsoffset NaN m, Bettung 1 m","Achsoffset 10 cm, Bettung 15 cm, Rohr verschieben"}){
            assertNull(text,ArAiProfilePositionCommand.parse(text));
        }
        for(String text:new String[]{"Achsoffset -10 cm, Bettung 15 cm","смещение оси -100 мм, подсыпка 150 мм","Achsoffset -0,1 m; Bettung 0,15 m"}){
            ArAiProfilePositionCommand p=ArAiProfilePositionCommand.parse(text);
            assertNotNull(text,p);assertEquals(-.1,p.offset,1e-9);assertEquals(.15,p.bedding,1e-9);
        }
    }
    @Test public void diameterCorrectionPreservesRawPointsAndHistory(){
        ArMeasure m=route();String id=pipe(m);
        ArMeasure.UtilityLine old=m.utilities().get(0);
        java.util.List<ArMeasure.Point> route=m.points();
        PipeCatalog.Entry next=ArAiDiameterCommand.replacement(KEY,160);
        assertTrue(m.correctPipeCatalog(old,next));
        ArMeasure.UtilityLine changed=m.utilities().get(0);
        assertEquals(id,changed.id);assertEquals(old.vertices,changed.vertices);
        assertEquals(old.spatialLength(m.scale()),changed.spatialLength(m.scale()),0);
        assertEquals(route,m.points());
        assertFalse(m.correctPipeCatalog(old,next));
        assertTrue(m.undo());assertEquals(KEY,m.utilities().get(0).catalogKey);
        assertTrue(m.redo());assertEquals(next.key(),m.utilities().get(0).catalogKey);
        assertEquals(old.vertices,m.utilities().get(0).vertices);
    }
    @Test public void linkedPipeAndInterruptedTrackingRejectCorrection() throws Exception{
        ArMeasure m=route();String id=pipe(m);
        ArMeasure.UtilityLine old=m.utilities().get(0);
        PipeCatalog.Entry next=ArAiDiameterCommand.replacement(KEY,160);
        m.setSegmentProfile(0,new JSONObject().put("width",.6).put("depth",1).put("utilities",new JSONArray().put(new JSONObject().put("utilityId",id))));
        assertFalse(m.correctPipeCatalog(old,next));
        assertTrue(m.undo());
        m.trackingLost();
        assertFalse(m.correctPipeCatalog(old,next));
        assertEquals(KEY,m.utilities().get(0).catalogKey);
    }
    @Test public void profileChangeDoesNotMoveRouteOrOtherSegment() throws Exception{
        ArMeasure m=route();pipe(m);
        java.util.List<ArMeasure.Point> route=m.points();
        java.util.List<ArMeasure.Point> observed=m.utilities().get(0).vertices;
        JSONObject other=new JSONObject().put("width",.5).put("depth",1.1);
        m.setSegmentProfile(1,other);
        ArAiProfilePositionCommand p=ArAiProfilePositionCommand.parse("Achsoffset -10 cm, Bettung 15 cm");
        JSONObject profile=new JSONObject().put("width",.6).put("depth",1).put("utilities",new JSONArray().put(new JSONObject().put("offset",p.offset).put("bedding",p.bedding)));
        m.setSegmentProfile(0,profile);
        assertEquals(other.toString(),m.segmentProfile(1));
        assertEquals(route,m.points());assertEquals(observed,m.utilities().get(0).vertices);
        assertTrue(m.undo());assertNull(m.segmentProfile(0));
        assertTrue(m.redo());assertEquals(profile.toString(),m.segmentProfile(0));
        assertEquals(observed,m.utilities().get(0).vertices);
    }
}
