package de.feldaufmass.pro;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArDraftComparisonTest {
    @Test public void resumeIgnoresKeyOrderAndNumericRepresentation() throws Exception {
        JSONObject cached=new JSONObject("{\"segments\":{\"B\":2.0,\"A\":1},\"points\":[1,2]}");
        JSONObject stored=new JSONObject("{\"points\":[1,2],\"segments\":{\"A\":1.0,\"B\":2}}");
        assertTrue(ArDraftStore.sameJson(cached,stored));
        stored.put("points",new org.json.JSONArray("[2,1]"));
        assertFalse(ArDraftStore.sameJson(cached,stored));
    }
}
