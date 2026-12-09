package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class LocalReferenceChainRiskTest {
    @Test public void cumulativeRiskDoesNotResetAtCellBoundaries(){
        LocalReferenceChainRisk risk=LocalReferenceChainRisk.SEED;
        for(int i=1;i<=10000;i++){
            LocalReferenceChainRisk next=risk.extend(0.002,Math.toRadians(0.01),4);
            assertTrue(next.known());
            assertTrue(next.metres>risk.metres);
            assertTrue(next.radians>risk.radians);
            risk=next;
        }
        assertTrue(risk.elevated());
    }

    @Test public void angularLeverageIncreasesRiskAtDistantPoint(){
        LocalReferenceChainRisk prior=LocalReferenceChainRisk.SEED.extend(0.003,Math.toRadians(0.2),0);
        assertTrue(prior.extend(0.001,0,8).metres>prior.extend(0.001,0,1).metres);
        assertTrue(prior.extend(0,0,0).metres>prior.metres);
    }

    @Test public void legacyUnknownHistoryCannotBecomeVerifiedByOneGoodLink(){
        assertFalse(LocalReferenceChainRisk.UNKNOWN.extend(0,0,4).known());
        assertFalse(LocalReferenceChainRisk.worst(LocalReferenceChainRisk.SEED,LocalReferenceChainRisk.UNKNOWN).known());
        assertFalse(LocalReferenceChainRisk.SEED.extend(0,Double.NaN,4).known());
        assertFalse(LocalReferenceChainRisk.valid(-1,0));
        assertFalse(LocalReferenceChainRisk.valid(Double.POSITIVE_INFINITY,0));
    }

    @Test public void alternativeChainCannotTradePositionRiskForAngularRisk(){
        LocalReferenceChainRisk old=new LocalReferenceChainRisk(.08,Math.toRadians(.8));
        assertFalse(new LocalReferenceChainRisk(.07,Math.toRadians(.9)).betterThan(old));
        assertFalse(new LocalReferenceChainRisk(.09,Math.toRadians(.7)).betterThan(old));
        assertFalse(new LocalReferenceChainRisk(.08,Math.toRadians(.8)).betterThan(old));
        assertTrue(new LocalReferenceChainRisk(.07,Math.toRadians(.8)).betterThan(old));
        assertTrue(new LocalReferenceChainRisk(.08,Math.toRadians(.7)).betterThan(old));
        assertTrue(old.betterThan(LocalReferenceChainRisk.UNKNOWN));
        assertFalse(LocalReferenceChainRisk.UNKNOWN.betterThan(old));
        LocalReferenceChainRisk worst=LocalReferenceChainRisk.worst(old,new LocalReferenceChainRisk(.09,Math.toRadians(.7)));
        assertEquals(.09,worst.metres,0);
        assertEquals(old.radians,worst.radians,0);
    }

    @Test public void riskWarningsRespectThresholdsAndUnknownEvidence(){
        assertFalse(new LocalReferenceChainRisk(.099,Math.toRadians(.99)).elevated());
        assertTrue(new LocalReferenceChainRisk(.10,0).elevated());
        assertTrue(new LocalReferenceChainRisk(0,Math.toRadians(1)).elevated());
        assertFalse(LocalReferenceChainRisk.UNKNOWN.warning().isEmpty());
        assertTrue(LocalReferenceChainRisk.SEED.warning().isEmpty());
        assertFalse(LocalReferenceChainRisk.SEED.extend(0,0,-1).known());
        assertFalse(LocalReferenceChainRisk.SEED.extend(Double.MAX_VALUE,Double.MAX_VALUE,2).known());
    }
}
