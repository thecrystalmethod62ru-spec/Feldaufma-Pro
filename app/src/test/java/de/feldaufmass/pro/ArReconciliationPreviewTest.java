package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArReconciliationPreviewTest {
    private static ArMeasure.Point p(String id,double x){return new ArMeasure.Point(x,0,0,id);}
    @Test public void onlyNewPointsAreHypotheticallyMovedAndSeamIsMeasured(){
        ArMeasure.Point a=p("a",0),b=p("b",2),c=p("c",4),d=p("d",6);
        ArReconciliationPreview baseline=new ArReconciliationPreview(Arrays.asList(a,b));
        List<ArMeasure.Point> path=Arrays.asList(a,b,c,d);
        ArReconciliationPreview.Result r=baseline.inspect(path,Collections.singletonList(path),Pose.makeTranslation(.2f,0,0));
        assertEquals(2,r.unchanged);assertEquals(2,r.added);assertEquals(1,r.seams);
        assertEquals(.2,r.maxNewShift,1e-6);assertEquals(.2,r.maxSeamLengthChange,1e-6);
        assertEquals(4,c.x,0);assertEquals(2,b.x,0);
    }
    @Test public void editedOriginalIsNotMistakenForNewAndMissingIsReported(){
        ArMeasure.Point a=p("a",0),b=p("b",2),edited=p("a",.3),c=p("c",4);
        ArReconciliationPreview baseline=new ArReconciliationPreview(Arrays.asList(a,b));
        List<ArMeasure.Point> path=Arrays.asList(edited,c);
        ArReconciliationPreview.Result r=baseline.inspect(path,Collections.singletonList(path),Pose.makeTranslation(.2f,0,0));
        assertEquals(1,r.edited);assertEquals(1,r.removed);assertEquals(1,r.added);
        assertEquals(0,r.seams);assertEquals(1,r.ambiguousSeams);
    }
    @Test public void noCorrectionProducesNoSeamChange(){
        ArMeasure.Point a=p("a",0),b=p("b",2);
        List<ArMeasure.Point> path=Arrays.asList(a,b);
        ArReconciliationPreview.Result r=new ArReconciliationPreview(Collections.singletonList(a))
            .inspect(path,Collections.singletonList(path),Pose.makeTranslation(0,0,0));
        assertEquals(1,r.seams);assertEquals(0,r.maxSeamLengthChange,0);
    }
    @Test(expected=IllegalArgumentException.class) public void conflictingIdsAreRejected(){
        new ArReconciliationPreview(Arrays.asList(p("a",0),p("a",2)));
    }
}
