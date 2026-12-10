package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArAiRecoveryStressTest {
    private static final long MIB=1024L*1024;
    private static final ArAiResourceGate.Decision OK=ArAiResourceGate.Decision.ALLOW;

    @Test public void unstableResourcesKeepAssistantPaused() {
        ArAiResourceGate.Recovery r=new ArAiResourceGate.Recovery();
        assertTrue(r.allow(OK,0));
        long t=1000;
        for(ArAiResourceGate.Decision d: ArAiResourceGate.Decision.values()){
            if(d==OK)continue;
            assertFalse(r.allow(d,t));
            assertFalse(r.allow(OK,t+1000));
            assertFalse(r.allow(OK,t+2000));
            assertFalse(r.allow(OK,t+3000));
            t+=3500;
        }
        assertFalse(r.allow(OK,t));
        assertTrue(r.allow(OK,t+500));
        assertFalse(r.allow(ArAiResourceGate.Decision.LOW_FPS,t+501));
    }

    @Test public void staleFramesAndResourcePressureFailClosed() {
        assertEquals(ArAiResourceGate.Decision.UNKNOWN,decision(30,5001,0,false,false,1024,64));
        assertEquals(ArAiResourceGate.Decision.UNKNOWN,decision(Double.NaN,0,0,false,false,1024,64));
        assertEquals(ArAiResourceGate.Decision.LOW_FPS,decision(23.99,0,0,false,false,1024,64));
        assertEquals(ArAiResourceGate.Decision.THERMAL,decision(30,0,3,false,false,1024,64));
        assertEquals(ArAiResourceGate.Decision.LOW_MEMORY,decision(30,0,0,false,false,256,64));
        assertEquals(ArAiResourceGate.Decision.JAVA_HEAP,decision(30,0,0,false,false,1024,218));
        assertEquals(ArAiResourceGate.Decision.POWER_SAVER,decision(30,0,0,true,false,1024,64));
        assertEquals(OK,decision(24,5000,2,false,false,257,64));
    }

    @Test public void clockRollbackRequiresNewHealthyInterval() {
        ArAiResourceGate.Recovery r=new ArAiResourceGate.Recovery();
        assertTrue(r.allow(OK,10000));
        assertFalse(r.allow(OK,9000));
        assertFalse(r.allow(OK,10000));
        assertFalse(r.allow(OK,11000));
        assertFalse(r.allow(OK,12999));
        assertTrue(r.allow(OK,13000));
    }

    private ArAiResourceGate.Decision decision(double fps,long age,int thermal,boolean saver,
            boolean lowMemory,long available,long used){
        return ArAiResourceGate.evaluate(fps,age,thermal,saver,lowMemory,available*MIB,128*MIB,used*MIB,256*MIB);
    }
}
