package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ArReconciliationPolicyTest {
    private static ArReconciliationPreview.Result preview(double shift,double seam){
        ArReconciliationPreview.Result p=new ArReconciliationPreview.Result();
        p.unchanged=2;p.added=1;p.seams=1;p.maxNewShift=shift;p.maxSeamLengthChange=seam;return p;
    }
    @Test public void toleranceIsContinuousAndBounded(){
        assertEquals(.01,ArReconciliationPolicy.tolerance(0),1e-9);
        assertEquals(.015,ArReconciliationPolicy.tolerance(3.5),1e-9);
        assertEquals(.02,ArReconciliationPolicy.tolerance(5),1e-9);
        assertEquals(.03,ArReconciliationPolicy.tolerance(10),1e-9);
        assertEquals(.04,ArReconciliationPolicy.tolerance(20),1e-9);
        assertEquals(.05,ArReconciliationPolicy.tolerance(1000),1e-9);
    }
    @Test public void shortRouteRejectsShiftThatLongRouteCanReview(){
        ArReconciliationPreview.Result p=preview(.025,.005);
        assertEquals(ArReconciliationPolicy.Decision.POSITION_CONFLICT,ArReconciliationPolicy.assess(p,3,.002,.025));
        assertEquals(ArReconciliationPolicy.Decision.REVIEW_POSSIBLE,ArReconciliationPolicy.assess(p,30,.002,.025));
    }
    @Test public void seamHasPriorityOverPositionConflict(){
        assertEquals(ArReconciliationPolicy.Decision.SEAM_CONFLICT,ArReconciliationPolicy.assess(preview(.1,.06),30,.002,.1));
    }
    @Test public void evidenceUncertaintyConsumesTolerance(){
        assertEquals(ArReconciliationPolicy.Decision.POSITION_CONFLICT,ArReconciliationPolicy.assess(preview(.04,.005),30,.015,.04));
        assertEquals(ArReconciliationPolicy.Decision.NO_VALID_EVIDENCE,ArReconciliationPolicy.assess(preview(0,0),2,.02,0));
    }
    @Test public void unknownOrEditedGeometryCannotBeApproved(){
        assertEquals(ArReconciliationPolicy.Decision.NO_BASELINE,ArReconciliationPolicy.assess(null,30,0,0));
        ArReconciliationPreview.Result p=preview(0,0);p.edited=1;
        assertEquals(ArReconciliationPolicy.Decision.EDIT_CONFLICT,ArReconciliationPolicy.assess(p,30,0,0));
        p.edited=0;p.removed=1;
        assertEquals(ArReconciliationPolicy.Decision.EDIT_CONFLICT,ArReconciliationPolicy.assess(p,30,0,0));
        assertEquals(ArReconciliationPolicy.Decision.NO_VALID_EVIDENCE,ArReconciliationPolicy.assess(p,Double.NaN,0,0));
    }
    @Test public void noNewPointsStillRequiresSmallPoseDifference(){
        ArReconciliationPreview.Result p=preview(0,0);p.added=0;
        assertEquals(ArReconciliationPolicy.Decision.NO_NEW_POINTS,ArReconciliationPolicy.assess(p,30,.002,.01));
        assertEquals(ArReconciliationPolicy.Decision.POSITION_CONFLICT,ArReconciliationPolicy.assess(p,30,.002,.1));
    }
}
