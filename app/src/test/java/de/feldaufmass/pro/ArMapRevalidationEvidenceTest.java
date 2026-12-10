package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArMapRevalidationEvidenceTest {
    private static final long S=1_000_000_000L;
    private static void miss(ArMapRevalidationEvidence e,long t,long rev,float x){
        e.observe(t,rev,new float[]{x,0,0},true,ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,"",100,false,false);
    }
    @Test public void onlyNearbyDiverseFreshMissesQualify(){
        ArMapRevalidationEvidence e=new ArMapRevalidationEvidence();
        miss(e,S,1,0);miss(e,2*S,1,.4f);miss(e,3*S,1,.6f);
        assertTrue(e.needsRecheck(4*S,1,new float[]{.5f,0,0}));
        assertFalse(e.needsRecheck(4*S,2,new float[]{.5f,0,0}));
        assertFalse(e.needsRecheck(4*S,1,new float[]{3,0,0}));
        assertFalse(e.needsRecheck(14*S,1,new float[]{.5f,0,0}));
        e.clear();assertFalse(e.needsRecheck(4*S,1,new float[]{.5f,0,0}));
    }
    @Test public void duplicateDarkAndStationaryFramesAreNotMapEvidence(){
        ArMapRevalidationEvidence e=new ArMapRevalidationEvidence();
        miss(e,S,1,0);miss(e,S,1,.4f);miss(e,2*S,1,0);miss(e,3*S,1,0);
        e.observe(4*S,1,new float[]{.5f,0,0},true,ArRecoveryStrategy.Cause.TOO_FEW_MATCHES,"dark",100,false,false);
        assertFalse(e.needsRecheck(4*S,1,new float[]{0,0,0}));
        miss(e,5*S,2,.5f);assertFalse(e.needsRecheck(5*S,2,new float[]{0,0,0}));
    }
}
