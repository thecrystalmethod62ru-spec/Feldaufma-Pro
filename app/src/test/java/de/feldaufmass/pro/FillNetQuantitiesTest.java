package de.feldaufmass.pro;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class FillNetQuantitiesTest {
 private final SteppedTrenchGeometry.Sole sole=new SteppedTrenchGeometry.Sole(1,1);
 private final SteppedTrenchGeometry geometry=new SteppedTrenchGeometry(Collections.singletonList(sole),90,90);
 private Map<String,List<FillLayerOrder.Layer>> layers(){
  return Collections.singletonMap(sole.id,Collections.singletonList(new FillLayerOrder.Layer("rest","Boden",0,true)));
 }
 private PipeLayout.Pipe pipe(String name,String id){
  return new PipeLayout.Pipe(name,0,.2,.01,.4).withUtilityId(id);
 }
 @Test public void partialLengthAndGap(){
  StationedUtility utility=new StationedUtility("p1","Rohr",false,"Rohr",Collections.singletonList(new StationedUtility.Span(2,8)),Collections.emptyList()).interrupt(4,5);
  FillNetQuantities.Result q=FillNetQuantities.calculateStationed(geometry,layers(),Collections.singletonList(pipe("Rohr","p1")),0,10,Collections.singletonList(utility));
  assertTrue(q.unresolved.isEmpty());
  assertEquals(10-5*Math.PI*.01,q.total.get("Boden"),1e-9);
  assertEquals(q.total.get("Boden"),q.bySole.get(sole.id).get("Boden"),1e-9);
 }
 @Test public void overlappingPipesAreNotDeductedTwice(){
  FillNetQuantities.Result q=FillNetQuantities.calculate(geometry,layers(),Arrays.asList(pipe("A",null),pipe("B",null)),10);
  assertEquals(2,q.unresolved.size());
  assertEquals(10,q.total.get("Boden"),1e-9);
 }
 @Test public void unlinkedStationedPipeIsReported(){
  StationedUtility utility=new StationedUtility("p1","Rohr",false,"Rohr",Collections.singletonList(new StationedUtility.Span(2,8)),Collections.emptyList());
  FillNetQuantities.Result q=FillNetQuantities.calculateStationed(geometry,layers(),Collections.emptyList(),0,10,Collections.singletonList(utility));
  assertFalse(q.unresolved.isEmpty());
  assertEquals(10,q.total.get("Boden"),1e-9);
 }
 @Test public void materialBoundarySplitsCircularDisplacement(){
  Map<String,List<FillLayerOrder.Layer>> stack=Collections.singletonMap(sole.id,Arrays.asList(new FillLayerOrder.Layer("sand","Sand",.5,false),new FillLayerOrder.Layer("rest","Boden",0,true)));
  FillNetQuantities.Result q=FillNetQuantities.calculate(geometry,stack,Collections.singletonList(pipe("A",null)),10);
  assertTrue(q.unresolved.isEmpty());
  assertEquals(5-5*Math.PI*.01,q.total.get("Sand"),1e-9);
  assertEquals(5-5*Math.PI*.01,q.total.get("Boden"),1e-9);
 }
}
