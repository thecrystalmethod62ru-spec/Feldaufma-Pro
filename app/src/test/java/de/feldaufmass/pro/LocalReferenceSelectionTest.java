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
        LocalReferenceSelection.Evidence evidence=verify(points,matches,Arrays.asList(9,17),0,1);
        assertEquals(8,evidence.confirmed.size());
        assertEquals(9,evidence.points.cardinality());
        assertTrue(evidence.views.get(0));
        assertFalse(evidence.views.get(1));
    }

    @Test public void eightClusteredMatchesCannotAuthorizeExtension(){
        List<Point3> points=new ArrayList<>();
        for(int i=0;i<8;i++)points.add(new Point3(i*0.01,0,1));
        assertTrue(verify(points,new int[]{0,1,2,3,4,5,6,7},Arrays.asList(8),0,1).confirmed.isEmpty());
    }

    private LocalReferenceSelection.Evidence verify(List<Point3> saved,int[] matches,List<Integer> ends,int level,int votes){
        List<Point3> fresh=new ArrayList<>();
        for(int j:matches)fresh.add(j<0?new Point3(4.5,0,1):saved.get(j));
        int[] levels=new int[saved.size()],support=new int[saved.size()];
        Arrays.fill(levels,level);Arrays.fill(support,votes);
        return LocalReferenceSelection.verifyViews(saved,fresh,matches,ends,levels,support);
    }

    @Test public void secondZoneRequiresRepeatedAndDistributedLandmarks(){
        List<Point3> saved=new ArrayList<>();
        for(int i=0;i<12;i++)saved.add(new Point3((i%4)*0.4,(i/4)*0.4,1));
        int[] matches={0,1,2,3,4,5,6,7,8,9,10,11,-1};
        assertTrue(verify(saved,matches,Arrays.asList(13),1,1).points.isEmpty());
        LocalReferenceSelection.Evidence accepted=verify(saved,matches,Arrays.asList(13),1,2);
        assertTrue(accepted.points.get(12));
        assertEquals(2,accepted.levels[12]);
        assertTrue(verify(saved,matches,Arrays.asList(13),LocalReferenceSelection.MAX_LEVEL,9).points.isEmpty());
    }

    @Test public void revisitingSeedShortensPathButCannotAuthorizeDistantZone(){
        List<Point3> saved=new ArrayList<>();
        for(int i=0;i<12;i++)saved.add(new Point3((i%4)*0.4,(i/4)*0.4,1));
        List<Point3> fresh=new ArrayList<>(saved);
        fresh.add(new Point3(13,0,1));
        int[] matches={0,1,2,3,4,5,6,7,8,9,10,11,-1};
        int[] levels=new int[12],support=new int[12];
        levels[11]=3;
        LocalReferenceSelection.Evidence result=LocalReferenceSelection.verifyViews(saved,fresh,matches,Arrays.asList(13),levels,support);
        assertEquals(Integer.valueOf(1),result.shorterPaths.get(11));
        assertFalse(result.points.get(12));
    }

    @Test public void singleStraightEdgeCannotLinkTwoZones(){
        List<Point3> saved=new ArrayList<>();
        int[] matches=new int[12];
        for(int i=0;i<12;i++){saved.add(new Point3(i*0.3,1,1));matches[i]=i;}
        assertTrue(verify(saved,matches,Arrays.asList(12),1,3).points.isEmpty());
    }
}
