package de.feldaufmass.pro;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class ArFittingViewAssociationTest {
    private static ArFittingViewAssociation.Observation ob(String rev,String id,long frame,double x,double u,boolean verified){
        return new ArFittingViewAssociation.Observation(rev,id,frame,x,0,0,u,verified);
    }
    private static ArFittingViewAssociation.Observation a(String id,double x){
        return ob("workspace:1",id,1_000_000_000L,x,.025,true);
    }
    private static ArFittingViewAssociation.Observation b(String id,double x){
        return ob("workspace:1",id,2_000_000_000L,x,.025,true);
    }
    @SafeVarargs private static <T> List<T> rows(T... items){return Arrays.asList(items);}
    @Test public void associatesSeparatedObjectsDespiteFrameLocalIdChanges(){
        List<ArFittingViewAssociation.Pair> pairs=ArFittingViewAssociation.associate(
                rows(a("1",0),a("2",.30)),rows(b("1",.31),b("2",.01)));
        assertEquals(2,pairs.size());
        assertEquals("1",pairs.get(0).previousId);assertEquals("2",pairs.get(0).currentId);
        assertEquals("2",pairs.get(1).previousId);assertEquals("1",pairs.get(1).currentId);
        assertEquals(.01,pairs.get(0).distanceM,1e-8);
    }
    @Test public void ambiguousNeighboursAreNotMerged(){
        assertTrue(ArFittingViewAssociation.associate(rows(a("a",0),a("b",.04)),rows(b("c",.02))).isEmpty());
        assertTrue(ArFittingViewAssociation.associate(rows(a("a",0)),rows(b("b",.01),b("c",.03))).isEmpty());
        assertEquals(1,ArFittingViewAssociation.associate(
                rows(a("a",0),a("b",.04),a("d",1)),rows(b("c",.02),b("e",1.01))).size());
    }
    @Test public void rejectsUnverifiedCoordinatesAndDiscontinuity(){
        for(ArFittingViewAssociation.Observation bad:rows(
                ob("workspace:2","b",2_000_000_000L,0,.025,true),
                ob("workspace:1","b",2_000_000_000L,0,.025,false),
                ob("workspace:1","b",2_000_000_000L,0,.051,true),
                ob("workspace:1","b",2_000_000_000L,Double.NaN,.025,true),
                ob("workspace:1","b",1_000_000_000L,0,.025,true),
                ob("workspace:1","b",12_000_000_000L,0,.025,true),
                b("b",.051))){
            assertTrue(ArFittingViewAssociation.associate(rows(a("a",0)),rows(bad)).isEmpty());
        }
    }
    @Test public void rejectsDuplicateIdsAndMixedFrames(){
        assertTrue(ArFittingViewAssociation.associate(rows(a("a",0),a("a",1)),rows(b("b",0))).isEmpty());
        assertTrue(ArFittingViewAssociation.associate(rows(a("a",0),b("b",1)),rows(b("c",0))).isEmpty());
        assertTrue(ArFittingViewAssociation.associate(Collections.emptyList(),rows(b("c",0))).isEmpty());
    }
}
