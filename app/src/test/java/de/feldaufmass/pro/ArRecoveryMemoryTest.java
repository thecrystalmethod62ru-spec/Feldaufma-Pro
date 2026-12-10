package de.feldaufmass.pro;
import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArRecoveryMemoryTest {
    @Test public void difficultyAccumulatesAndEasyRestoresDecay(){
        int n=ArCoverageMemory.nextRecoveryScore(0,true);
        assertEquals(2,n);
        assertEquals(4,ArCoverageMemory.nextRecoveryScore(n,true));
        assertEquals(6,ArCoverageMemory.nextRecoveryScore(6,true));
        assertEquals(1,ArCoverageMemory.nextRecoveryScore(n,false));
        assertEquals(0,ArCoverageMemory.nextRecoveryScore(1,false));
        assertEquals(0,ArCoverageMemory.nextRecoveryScore(0,false));
    }
    @Test public void recordsAreSmallAndRejectInvalidData() throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        ArCoverageMemory.writeRecovery(new DataOutputStream(bytes),4);
        assertEquals(5,bytes.size());
        assertEquals(4,ArCoverageMemory.readRecovery(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))));
        byte[] bad=bytes.toByteArray();bad[4]=99;
        assertEquals(0,ArCoverageMemory.readRecovery(new DataInputStream(new ByteArrayInputStream(bad))));
        assertNotEquals(ArCoverageMemory.key(new double[]{0,0,0}),ArCoverageMemory.key(new double[]{4,0,0}));
    }
}
