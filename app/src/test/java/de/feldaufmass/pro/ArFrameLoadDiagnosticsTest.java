package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArFrameLoadDiagnosticsTest {
    @Test public void countsOverlappingFactorsWithoutAttributingCausality(){
        ArFrameLoadDiagnostics d=new ArFrameLoadDiagnostics();
        d.observe(2000,22,ArFrameLoadDiagnostics.HEAT|ArFrameLoadDiagnostics.SEARCH);
        d.observe(4000,20,ArFrameLoadDiagnostics.SEARCH);
        d.observe(6000,23,0);
        d.observe(8000,30,ArFrameLoadDiagnostics.HEAT);
        String report=d.report();
        assertTrue(report.contains("3 Messfenster"));
        assertTrue(report.contains("1 anhaltende"));
        assertTrue(report.contains("Thermik: 1"));
        assertTrue(report.contains("Positionssuche aktiv: 2"));
        assertTrue(report.contains("ohne erfassten Begleitfaktor: 1"));
        assertTrue(report.contains("kein Ursachennachweis"));
    }
    @Test public void gapsAndSessionResetBreakConsecutiveWindows(){
        ArFrameLoadDiagnostics d=new ArFrameLoadDiagnostics();
        d.observe(2000,20,0);
        d.observe(2000,20,0);
        d.observe(20000,20,0);
        d.resetSequence();
        d.observe(22000,20,0);
        d.observe(24000,Double.NaN,0);
        assertTrue(d.report().contains("3 Messfenster"));
        assertTrue(d.report().contains("0 anhaltende"));
        d.observe(26000,20,0);
        assertTrue(d.report().contains("1 anhaltende"));
    }
    @Test public void optionalWorkRequiresFiveHealthyWindowsAfterSustainedLowFps(){
        ArFrameLoadDiagnostics d=new ArFrameLoadDiagnostics();
        d.observe(2000,22,0);
        assertTrue(d.allowOptionalWork());
        d.observe(4000,23,0);
        assertFalse(d.allowOptionalWork());
        for(long t=6000;t<=12000;t+=2000)d.observe(t,29,0);
        assertFalse(d.allowOptionalWork());
        d.observe(14000,27,0);
        for(long t=16000;t<=22000;t+=2000)d.observe(t,28,0);
        assertFalse(d.allowOptionalWork());
        d.observe(24000,28,0);
        assertTrue(d.allowOptionalWork());
        assertTrue(d.report().contains("Lastschutz-Aktivierungen: 1"));
    }
    @Test public void pausesAndSamplingGapsDoNotReleaseBackoff(){
        ArFrameLoadDiagnostics d=new ArFrameLoadDiagnostics();
        d.observe(2000,20,0);
        d.observe(4000,20,0);
        d.observe(6000,30,0);
        d.observe(8000,30,0);
        d.resetSequence();
        for(long t=60000;t<=66000;t+=2000)d.observe(t,30,0);
        assertFalse(d.allowOptionalWork());
        d.observe(90000,30,0);
        assertFalse(d.allowOptionalWork());
        for(long t=92000;t<=98000;t+=2000)d.observe(t,30,0);
        assertTrue(d.allowOptionalWork());
    }
}
