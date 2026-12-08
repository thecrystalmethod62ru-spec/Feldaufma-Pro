package de.feldaufmass.pro;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class PendingArUtilitiesTest {
    private JSONObject utility(String id) throws Exception {
        return new JSONObject().put("utilityId",id).put("name","Kabel").put("suggestedOffset",0.125);
    }

    @Test public void savingProfileRetainsOnlyUnassignedUniqueUtilities() throws Exception {
        JSONObject before=new JSONObject().put("pendingArUtilities",new JSONArray()
            .put(utility("a")).put(utility("b")).put(utility("b")));
        JSONObject after=new JSONObject().put("pipes",new JSONArray()
            .put(new JSONObject().put("utilityId","a")));
        PipeLayoutStore.retainPendingUtilities(before,after);
        JSONArray pending=after.getJSONArray("pendingArUtilities");
        assertEquals(1,pending.length());
        assertEquals("b",pending.getJSONObject(0).getString("utilityId"));
        assertEquals(0.125,pending.getJSONObject(0).getDouble("suggestedOffset"),0.00001);
        assertEquals(3,before.getJSONArray("pendingArUtilities").length());
    }

    @Test public void copyingProfileDoesNotCopySourceMeasurementLinks() throws Exception {
        JSONObject target=new JSONObject().put("pendingArUtilities",new JSONArray().put(utility("target")));
        JSONObject copy=new JSONObject().put("pendingArUtilities",new JSONArray().put(utility("source")));
        PipeLayoutStore.retainPendingUtilities(target,copy);
        assertEquals("target",copy.getJSONArray("pendingArUtilities").getJSONObject(0).getString("utilityId"));
        PipeLayoutStore.retainPendingUtilities(null,copy);
        assertFalse(copy.has("pendingArUtilities"));
    }
}
