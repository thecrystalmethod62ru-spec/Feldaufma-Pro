package de.feldaufmass.pro;
import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArCoverageMemoryTest {
    @Test public void stableCellKeysIncludingNegativeAndLongRoutes(){
        assertEquals("0_0_-1.cov",ArCoverageMemory.key(new double[]{3.9,0,-.01}));
        assertEquals("250_0_0.cov",ArCoverageMemory.key(new double[]{1000,0,0}));
        assertNull(ArCoverageMemory.key(new double[]{Double.NaN,0,0}));
    }
    @Test public void onlyFreshMatchingDeficitIsRecurring(){
        assertTrue(ArCoverageMemory.recurring(ArLocalCoverage.Deficit.SPREAD,ArLocalCoverage.Deficit.SPREAD));
        assertFalse(ArCoverageMemory.recurring(ArLocalCoverage.Deficit.SPREAD,ArLocalCoverage.Deficit.LANDMARKS));
        assertFalse(ArCoverageMemory.recurring(ArLocalCoverage.Deficit.NONE,ArLocalCoverage.Deficit.NONE));
        assertFalse(ArCoverageMemory.recurring(null,ArLocalCoverage.Deficit.SPREAD));
    }
    @Test public void boundedRecordRoundTripAndInvalidDataRejected() throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        ArCoverageMemory.write(new DataOutputStream(bytes),ArLocalCoverage.Deficit.PROVENANCE);
        assertEquals(5,bytes.size());
        assertEquals(ArLocalCoverage.Deficit.PROVENANCE,ArCoverageMemory.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
        bytes.write(1);
        assertNull(ArCoverageMemory.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
        assertNull(ArCoverageMemory.read(new DataInputStream(new ByteArrayInputStream(new byte[5]))));
    }
}
