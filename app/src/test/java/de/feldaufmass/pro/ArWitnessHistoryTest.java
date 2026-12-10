package de.feldaufmass.pro;

import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArWitnessHistoryTest {
    @Test public void stableIdentifierUsesGeometryAndDescriptorNotRowIndex(){
        byte[] descriptor=new byte[32];
        long id=ArWitnessHistory.identifier(1,2,3,descriptor);
        assertEquals(id,ArWitnessHistory.identifier(1,2,3,descriptor.clone()));
        assertNotEquals(id,ArWitnessHistory.identifier(1,2,3.01,descriptor));
        descriptor[0]=1;
        assertNotEquals(id,ArWitnessHistory.identifier(1,2,3,descriptor));
    }
    @Test public void onlyDistinctDaysCountAndMissingPointsAreNotPenalized(){
        ArWitnessHistory h=new ArWitnessHistory();
        assertTrue(h.observe(100,new long[]{1,2,1}));
        assertFalse(h.observe(100,new long[]{1,2}));
        assertTrue(h.observe(101,new long[]{1}));
        assertEquals(2,h.days(1,101));assertEquals(1,h.days(2,101));
        assertFalse(h.observe(99,new long[]{1}));
        assertEquals(0,h.days(1,99));assertEquals(0,h.days(1,132));
        assertTrue(h.observe(132,new long[]{1}));
        assertEquals(1,h.days(1,132));
    }
    @Test public void boundedRecordsRoundTripAndDoNotInflateDays() throws Exception {
        ArWitnessHistory h=new ArWitnessHistory();
        for(int batch=0;batch<3;batch++){
            long[] keys=new long[128];
            for(int i=0;i<keys.length;i++)keys[i]=batch*128+i;
            h.observe(100,keys);
        }
        assertEquals(0,h.days(0,100));
        assertEquals(1,h.days(383,100));
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        h.write(new DataOutputStream(bytes));
        ArWitnessHistory copy=ArWitnessHistory.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(1,copy.days(383,100));
        assertFalse(copy.observe(100,new long[]{383}));
        assertTrue(copy.observe(101,new long[]{383}));
        assertEquals(2,copy.days(383,101));
        assertFalse(copy.observe(102,new long[129]));
    }
}
