package de.feldaufmass.pro;

import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArCoverageDayHistoryTest {
    @Test public void repeatedSameDayObservationsNeverCountAsIndependentDays(){
        ArCoverageMemory.DayHistory h=ArCoverageMemory.nextDay(null,100,false);
        h=ArCoverageMemory.nextDay(h,100,true);
        for(int i=0;i<20;i++)h=ArCoverageMemory.nextDay(h,100,true);
        assertEquals(1,h.difficultDays);
        assertEquals(0,ArCoverageMemory.dayPriority(h,100));
        assertSame(h,ArCoverageMemory.nextDay(h,100,false));
        h=ArCoverageMemory.nextDay(h,101,true);
        assertEquals(2,h.difficultDays);
        assertEquals(4,ArCoverageMemory.dayPriority(h,101));
    }
    @Test public void freshEasyDayResetsAndClockRollbackDoesNotPromote(){
        ArCoverageMemory.DayHistory h=ArCoverageMemory.nextDay(null,100,true);
        h=ArCoverageMemory.nextDay(h,101,true);
        assertSame(h,ArCoverageMemory.nextDay(h,99,true));
        assertEquals(0,ArCoverageMemory.dayPriority(h,99));
        assertEquals(0,ArCoverageMemory.dayPriority(h,132));
        assertEquals(1,ArCoverageMemory.nextDay(h,132,true).difficultDays);
        assertEquals(0,ArCoverageMemory.nextDay(h,102,false).difficultDays);
    }
    @Test public void recordRoundTripsAndCorruptCountIsRejected() throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        ArCoverageMemory.writeDays(new DataOutputStream(bytes),new ArCoverageMemory.DayHistory(100,2));
        byte[] raw=bytes.toByteArray();
        ArCoverageMemory.DayHistory h=ArCoverageMemory.readDays(new DataInputStream(new ByteArrayInputStream(raw)));
        assertNotNull(h);assertEquals(100L,h.day);assertEquals(2,h.difficultDays);
        raw[raw.length-1]=9;
        assertNull(ArCoverageMemory.readDays(new DataInputStream(new ByteArrayInputStream(raw))));
        assertEquals(1L,ArCoverageMemory.utcDay(86400000L));
    }
}
