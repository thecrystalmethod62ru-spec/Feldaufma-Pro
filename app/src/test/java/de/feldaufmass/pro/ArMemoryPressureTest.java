package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArMemoryPressureTest {
    private static final long M=1024L*1024;
    @Test public void spikesDoNotTriggerAndSustainedGrowthDoes(){
        ArMemoryPressure p=new ArMemoryPressure();
        assertFalse(p.observe(0,20*M,256*M,100*M));
        assertFalse(p.observe(2000,20*M,256*M,180*M));
        assertFalse(p.observe(4000,20*M,256*M,100*M));
        assertFalse(p.observe(6000,20*M,256*M,170*M));
        assertFalse(p.observe(8000,20*M,256*M,171*M));
        assertTrue(p.observe(10000,20*M,256*M,172*M));
        assertTrue(p.recentPressure(10000));assertFalse(p.recentPressure(40000));
    }
    @Test public void javaPressureIsRateLimitedAndOldSamplesExpire(){
        ArMemoryPressure p=new ArMemoryPressure();
        assertFalse(p.observe(0,240*M,256*M,100*M));
        assertFalse(p.observe(2000,240*M,256*M,100*M));
        assertFalse(p.observe(20000,240*M,256*M,100*M));
        assertFalse(p.observe(22000,240*M,256*M,100*M));
        assertTrue(p.observe(24000,240*M,256*M,100*M));
        for(long t=26000;t<54000;t+=2000)assertFalse(p.observe(t,240*M,256*M,100*M));
        assertTrue(p.observe(54000,240*M,256*M,100*M));
    }
}
