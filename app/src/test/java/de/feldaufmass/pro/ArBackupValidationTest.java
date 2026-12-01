package de.feldaufmass.pro;

import org.junit.Test;
import org.json.JSONObject;
import org.json.JSONArray;
import static org.junit.Assert.*;

public class ArBackupValidationTest {
    @Test public void acceptsKnownArKeysOnly(){
        for(String key:new String[]{"arDraftV1","arTrenchSectionsV1","arControlHistoryV1","arInventorySnapshotsV1","arCoverObservationsV1","arReferencePhoto:ref-1","arSectionCorrection:p1_p2_p3_p4"})
            assertTrue(key,MainActivity.isArBackupKey(key));
        for(String key:new String[]{"arUnknown","arReferencePhoto:../file","arReferencePhoto:","arSectionCorrection:bad/key"})
            assertFalse(key,MainActivity.isArBackupKey(key));
    }
    @Test public void archivedGeometryAndHistoryAccepted() throws Exception {
        ArMeasure measure=new ArMeasure();
        String id=measure.createUtility("Rohr","test","Testrohr");
        assertTrue(measure.appendUtilityPoint(id,new ArMeasure.Point(0,-1,0)));
        assertTrue(measure.appendUtilityPoint(id,new ArMeasure.Point(4,-1,0)));
        JSONObject draft=measure.draft();
        MainActivity.validateArBackupValue("arDraftV1",draft.toString());
        JSONObject snapshot=new JSONObject().put("time",123L).put("draft",draft)
            .put("coverObservations",new JSONArray()).put("controlHistory",new JSONArray())
            .put("trenchSections",new JSONArray()).put("sectionCorrections",new JSONObject());
        MainActivity.validateArBackupValue("arInventorySnapshotsV1",new JSONArray().put(snapshot).toString());
        MainActivity.validateArBackupValue("arCoverObservationsV1","[]");
        ArMeasure restored=new ArMeasure();
        restored.restoreDraft(new JSONObject(draft.toString()));
        assertEquals(id,restored.utilities().get(0).id);
        assertTrue(restored.isInterrupted());
    }
    @Test(expected=org.json.JSONException.class)
    public void rejectsUnknownDraftVersion() throws Exception {
        MainActivity.validateArBackupValue("arDraftV1","{\"version\":999}");
    }
    @Test(expected=org.json.JSONException.class)
    public void rejectsArchiveWithoutDraft() throws Exception {
        MainActivity.validateArBackupValue("arInventorySnapshotsV1","[{\"time\":123}]");
    }
}
