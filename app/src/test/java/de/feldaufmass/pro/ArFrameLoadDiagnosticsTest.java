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
}
