package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArCrossMapEvidenceTest {
    private static final long S=1_000_000_000L;
    private final Object anchor=new Object();
    private final ArCrossMapEvidence gate=new ArCrossMapEvidence();
    private static Pose pose(float x){return Pose.makeTranslation(x,0,0);}
    private static ArWorkspacePoseGate.Geometry geometry(){
        ArWorkspacePoseGate.Geometry g=new ArWorkspacePoseGate.Geometry();
        g.add(0,0,0);g.add(20,0,0);return g;
    }
    private Pose observe(long t,float shift,float camera){
        return gate.observe(t*S,t*S,1,anchor,pose(shift),25,30,geometry(),new float[]{camera,0,0});
    }
    @Test public void stableLargeDifferenceIsEvidenceButNotAnAppliedCorrection(){
        assertNull(observe(1,.5f,0));assertNull(observe(2,.5f,.04f));
        Pose relation=observe(3,.5f,.12f);
        assertNotNull(relation);assertEquals(.5f,relation.tx(),.00001);
    }
    @Test public void stationaryCameraCannotConfirmCrossMapRelation(){
        assertNull(observe(1,.5f,0));assertNull(observe(2,.5f,0));assertNull(observe(3,.5f,0));
        assertTrue(gate.awaitingParallax());
        assertNotNull(observe(4,.5f,.1f));
    }
    @Test public void inconsistentRelationRestartsEvidence(){
        assertNull(observe(1,.5f,0));assertNull(observe(2,.5f,.05f));
        assertNull(observe(3,.8f,.1f));assertEquals(1,gate.count());
    }
    @Test public void staleResultCannotCompleteSequence(){
        assertNull(observe(1,.5f,0));assertNull(observe(2,.5f,.05f));
        assertNull(gate.observe(3*S,6*S,1,anchor,pose(.5f),25,30,geometry(),new float[]{.12f,0,0}));
        assertEquals(0,gate.count());
    }
    @Test public void changedAnchorCannotReusePreviousEvidence(){
        assertNull(observe(1,.5f,0));assertNull(observe(2,.5f,.05f));
        assertNull(gate.observe(3*S,3*S,1,new Object(),pose(.5f),25,30,geometry(),new float[]{.12f,0,0}));
        assertEquals(1,gate.count());
    }
}
