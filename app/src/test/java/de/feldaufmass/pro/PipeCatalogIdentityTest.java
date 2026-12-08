package de.feldaufmass.pro;

import org.junit.Test;
import java.util.Collections;
import static org.junit.Assert.*;

public class PipeCatalogIdentityTest {
    private PipeLayout.Pipe sample() {
        return new PipeLayout.Pipe("Trinkwasser",0.05,0.11,0.01,0.10,0.02,0.6,true,
            "sole-1","ar-utility-1","Trinkwasser|PE 100|SDR 11|110");
    }

    @Test public void positionEditRetainsIdentityAndDimensions() {
        PipeLayout.Pipe before=sample(), after=before.withPosition(-0.02,0.15);
        assertEquals(before.catalogKey,after.catalogKey);
        assertEquals(before.utilityId,after.utilityId);
        assertEquals(before.soleId,after.soleId);
        assertEquals(before.diameter,after.diameter,1e-9);
        assertEquals(before.wall,after.wall,1e-9);
        assertEquals(before.minGap,after.minGap,1e-9);
        assertEquals(before.minCover,after.minCover,1e-9);
        assertTrue(after.fixed);
        assertEquals(-0.02,after.offset,1e-9);
        assertEquals(0.15,after.bedding,1e-9);
    }

    @Test public void linkingDoesNotChangeCatalogSelection() {
        PipeLayout.Pipe before=sample(), after=before.withUtilityId("schutzrohr:1");
        assertEquals(before.catalogKey,after.catalogKey);
        assertEquals("schutzrohr:1",after.utilityId);
        assertEquals(before.soleId,after.soleId);
    }

    @Test public void jsonRoundTripPreservesAllUtilityMetadata() throws Exception {
        PipeLayout.Pipe before=sample();
        PipeLayout.Pipe after=PipeLayoutStore.decode(PipeLayoutStore.encode(Collections.singletonList(before)).toString()).get(0);
        assertEquals(before.catalogKey,after.catalogKey);
        assertEquals(before.utilityId,after.utilityId);
        assertEquals(before.soleId,after.soleId);
        assertEquals(before.name,after.name);
        assertEquals(before.offset,after.offset,1e-9);
        assertEquals(before.diameter,after.diameter,1e-9);
        assertEquals(before.wall,after.wall,1e-9);
        assertEquals(before.bedding,after.bedding,1e-9);
        assertEquals(before.minGap,after.minGap,1e-9);
        assertEquals(before.minCover,after.minCover,1e-9);
        assertTrue(after.fixed);
    }

    @Test public void legacyProfileWithoutCatalogKeyStillLoads() throws Exception {
        PipeLayout.Pipe pipe=PipeLayoutStore.decode("[{\"name\":\"Rohr\",\"offset\":0,\"diameter\":0.1,\"wall\":0.01,\"bedding\":0.1}]").get(0);
        assertNull(pipe.catalogKey);
        assertNull(pipe.utilityId);
        assertNull(pipe.soleId);
        assertFalse(pipe.fixed);
        assertFalse(PipeLayoutStore.encode(Collections.singletonList(pipe)).getJSONObject(0).has("catalogKey"));
    }
}
