package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArAimFeedbackTest {
    private static long ms(long t){return t*1_000_000L;}
    @Test public void stableTargetPulsesOnceAndRequiresSustainedLoss(){
        ArAimFeedback feedback=new ArAimFeedback();
        assertFalse(feedback.update(ms(100),true,true));
        assertFalse(feedback.update(ms(200),true,true));
        assertTrue(feedback.update(ms(280),true,true));
        assertFalse(feedback.update(ms(500),true,true));
        assertFalse(feedback.update(ms(600),true,false));
        assertFalse(feedback.update(ms(700),true,true));
        assertFalse(feedback.update(ms(1500),true,true));
        assertFalse(feedback.update(ms(1600),true,false));
        assertFalse(feedback.update(ms(1800),true,false));
        assertFalse(feedback.update(ms(1950),true,false));
        assertFalse(feedback.update(ms(2000),true,true));
        assertTrue(feedback.update(ms(2180),true,true));
    }
    @Test public void ineligibleAndDuplicateFramesNeverPulse(){
        ArAimFeedback feedback=new ArAimFeedback();
        assertFalse(feedback.update(ms(100),true,true));
        assertFalse(feedback.update(ms(300),false,true));
        assertFalse(feedback.update(ms(400),true,true));
        assertFalse(feedback.update(ms(400),true,true));
        assertTrue(feedback.update(ms(580),true,true));
        assertFalse(feedback.update(ms(600),false,true));
        assertFalse(feedback.update(ms(700),true,true));
        assertFalse(feedback.update(ms(880),true,true));
        for(long t=1080;t<=1680;t+=200)assertFalse(feedback.update(ms(t),true,true));
        assertTrue(feedback.update(ms(1780),true,true));
    }
    @Test public void stallsAndRewindsRequireFreshReadiness(){
        ArAimFeedback feedback=new ArAimFeedback();
        assertFalse(feedback.update(ms(100),true,true));
        assertFalse(feedback.update(ms(600),true,true));
        assertFalse(feedback.update(ms(700),true,true));
        assertTrue(feedback.update(ms(780),true,true));
        assertFalse(feedback.update(ms(20),true,true));
        assertFalse(feedback.update(ms(100),true,true));
        assertTrue(feedback.update(ms(200),true,true));
    }
}
