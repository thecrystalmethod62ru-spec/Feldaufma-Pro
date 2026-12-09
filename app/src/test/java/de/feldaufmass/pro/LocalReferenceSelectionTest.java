package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import org.opencv.core.Point3;
import static org.junit.Assert.*;

public class LocalReferenceSelectionTest {
    @Test public void onlyCorroboratedViewCanExtendMap(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<8;i++)points.add(new Point3((i%4)*0.4,(i/4)*0.4,1));
        int[] matches={0,1,2,3,4,5,6,7,-1,0,0,0,0,0,0,0,0};
        LocalReferenceSelection.Evidence evidence=LocalReferenceSelection.verifyViews(points,matches,Arrays.asList(9,17));
        assertEquals(8,evidence.confirmed.size());
        assertEquals(9,evidence.points.cardinality());
        assertTrue(evidence.views.get(0));
        assertFalse(evidence.views.get(1));
    }

    @Test public void eightClusteredMatchesCannotAuthorizeExtension(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<8;i++)points.add(new Point3(i*0.01,0,1));
        assertTrue(LocalReferenceSelection.verifyViews(points,new int[]{0,1,2,3,4,5,6,7},
                Arrays.asList(8)).confirmed.isEmpty());
    }
}
