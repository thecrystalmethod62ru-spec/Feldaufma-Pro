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

 @Test public void twoSolesWithOuterAndInternalSlopesBalance(){
  SteppedTrenchGeometry.Sole shallow=new SteppedTrenchGeometry.Sole(.5,1);
  SteppedTrenchGeometry.Sole deep=new SteppedTrenchGeometry.Sole(.5,1.5);
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(shallow,deep),45,45,Arrays.asList(45.0));
  Map<String,List<FillLayerOrder.Layer>> stacks=new LinkedHashMap<>();
  stacks.put(shallow.id,Collections.singletonList(new FillLayerOrder.Layer("a","Sand",0,true)));
  stacks.put(deep.id,Collections.singletonList(new FillLayerOrder.Layer("b","Boden",0,true)));
  FillMaterialQuantities.Result gross=FillMaterialQuantities.calculate(g,stacks,10);
  assertEquals(10,gross.total.get("Sand"),1e-9);
  assertEquals(25,gross.total.get("Boden"),1e-9);
  assertEquals(g.volume(10),gross.total.values().stream().mapToDouble(Double::doubleValue).sum(),1e-9);
  assertEquals(0,gross.unassignedVolume,1e-9);
  PipeLayout.Pipe a=new PipeLayout.Pipe("A",-.5,.2,.01,.7,0,0,false,shallow.id);
  PipeLayout.Pipe b=new PipeLayout.Pipe("B",.5,.2,.01,.1,0,0,false,deep.id);
  FillNetQuantities.Result net=FillNetQuantities.calculate(g,stacks,Arrays.asList(a,b),10);
  assertTrue(net.unresolved.isEmpty());
  assertEquals(10-.1*Math.PI,net.total.get("Sand"),1e-9);
  assertEquals(25-.1*Math.PI,net.total.get("Boden"),1e-9);
 }
 @Test public void missingSoleStackRemainsUnassigned(){
  SteppedTrenchGeometry.Sole shallow=new SteppedTrenchGeometry.Sole(.5,1);
  SteppedTrenchGeometry.Sole deep=new SteppedTrenchGeometry.Sole(.5,1.2);
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(shallow,deep),90,90);
  Map<String,List<FillLayerOrder.Layer>> stacks=Collections.singletonMap(shallow.id,Collections.singletonList(new FillLayerOrder.Layer("a","Sand",0,true)));
  FillMaterialQuantities.Result gross=FillMaterialQuantities.calculate(g,stacks,10);
  assertEquals(5,gross.total.get("Sand"),1e-9);
  assertEquals(6,gross.unassignedVolume,1e-9);
  assertEquals(g.volume(10),gross.total.get("Sand")+gross.unassignedVolume,1e-9);
 }

 @Test public void threeSolesWithSharedMaterialPreserveIndividualAndTotalVolumes(){
  SteppedTrenchGeometry.Sole a=new SteppedTrenchGeometry.Sole(.4,1);
  SteppedTrenchGeometry.Sole b=new SteppedTrenchGeometry.Sole(.5,1.2);
  SteppedTrenchGeometry.Sole c=new SteppedTrenchGeometry.Sole(.6,1.5);
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(a,b,c),90,90);
  Map<String,List<FillLayerOrder.Layer>> stacks=new LinkedHashMap<>();
  for(SteppedTrenchGeometry.Sole s:g.soles)
   stacks.put(s.id,Collections.singletonList(new FillLayerOrder.Layer("rest","Boden",0,true)));
  FillMaterialQuantities.Result q=FillMaterialQuantities.calculate(g,stacks,10);
  assertEquals(4,q.bySole.get(a.id).get("Boden"),1e-9);
  assertEquals(6,q.bySole.get(b.id).get("Boden"),1e-9);
  assertEquals(9,q.bySole.get(c.id).get("Boden"),1e-9);
  assertEquals(19,q.total.get("Boden"),1e-9);
  assertEquals(0,q.unassignedVolume,1e-9);
 }

 @Test public void partiallyFilledSlopedTrenchBalancesAssignedAndUnassigned(){
  SteppedTrenchGeometry.Sole s=new SteppedTrenchGeometry.Sole(1,1);
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Collections.singletonList(s),45,45);
  Map<String,List<FillLayerOrder.Layer>> stacks=Collections.singletonMap(s.id,
   Collections.singletonList(new FillLayerOrder.Layer("sand","Sand",.5,false)));
  FillMaterialQuantities.Result q=FillMaterialQuantities.calculate(g,stacks,10);
  assertEquals(7.5,q.total.get("Sand"),1e-9);
  assertEquals(12.5,q.unassignedVolume,1e-9);
  assertEquals(g.volume(10),q.total.get("Sand")+q.unassignedVolume,1e-9);
 }

 @Test public void pipeAcrossTwoSolesSplitsDisplacement(){
  SteppedTrenchGeometry.Sole a=new SteppedTrenchGeometry.Sole(.5,1);
  SteppedTrenchGeometry.Sole b=new SteppedTrenchGeometry.Sole(.5,1.2);
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(a,b),90,90);
  Map<String,List<FillLayerOrder.Layer>> stacks=new LinkedHashMap<>();
  stacks.put(a.id,Collections.singletonList(new FillLayerOrder.Layer("a","Sand",0,true)));
  stacks.put(b.id,Collections.singletonList(new FillLayerOrder.Layer("b","Boden",0,true)));
  PipeLayout.Pipe p=new PipeLayout.Pipe("Rohr",0,.2,.01,.5,0,0,false,a.id);
  FillNetQuantities.Result q=FillNetQuantities.calculate(g,stacks,Collections.singletonList(p),10);
  assertTrue(q.unresolved.isEmpty());
  assertEquals(5-.05*Math.PI,q.total.get("Sand"),1e-9);
  assertEquals(6-.05*Math.PI,q.total.get("Boden"),1e-9);
 }
 @Test public void pipeIntersectingStepRemainsUnresolved(){
  SteppedTrenchGeometry.Sole a=new SteppedTrenchGeometry.Sole(.5,1);
  SteppedTrenchGeometry.Sole b=new SteppedTrenchGeometry.Sole(.5,1.2);
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(a,b),90,90);
  Map<String,List<FillLayerOrder.Layer>> stacks=new LinkedHashMap<>();
  for(SteppedTrenchGeometry.Sole s:g.soles)stacks.put(s.id,Collections.singletonList(new FillLayerOrder.Layer("rest","Boden",0,true)));
  FillNetQuantities.Result q=FillNetQuantities.calculate(g,stacks,Collections.singletonList(new PipeLayout.Pipe("Rohr",0,.2,.01,.05)),10);
  assertEquals(1,q.unresolved.size());
  assertEquals(11,q.total.get("Boden"),1e-9);
 }

 @Test public void pipeInOuterSlopeIsDeducted(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Collections.singletonList(sole),45,45);
  PipeLayout.Pipe p=new PipeLayout.Pipe("Rohr",-.7,.2,.01,.5);
  FillNetQuantities.Result q=FillNetQuantities.calculate(g,layers(),Collections.singletonList(p),10);
  assertTrue(q.unresolved.isEmpty());
  assertEquals(20-.1*Math.PI,q.total.get("Boden"),1e-9);
 }
 @Test public void pipeInInternalSlopeIsAssignedToDeeperSole(){
  SteppedTrenchGeometry.Sole a=new SteppedTrenchGeometry.Sole(.5,1);
  SteppedTrenchGeometry.Sole b=new SteppedTrenchGeometry.Sole(.5,1.5);
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(a,b),90,90,Arrays.asList(45.0));
  Map<String,List<FillLayerOrder.Layer>> stacks=new LinkedHashMap<>();
  stacks.put(a.id,Collections.singletonList(new FillLayerOrder.Layer("a","Sand",0,true)));
  stacks.put(b.id,Collections.singletonList(new FillLayerOrder.Layer("b","Boden",0,true)));
  PipeLayout.Pipe p=new PipeLayout.Pipe("Rohr",0,.2,.01,.6);
  FillNetQuantities.Result q=FillNetQuantities.calculate(g,stacks,Collections.singletonList(p),10);
  assertTrue(q.unresolved.isEmpty());
  assertEquals(5,q.total.get("Sand"),1e-9);
  assertEquals(13.75-.1*Math.PI,q.total.get("Boden"),1e-9);
 }
 @Test public void pipeOutsideSlopeIsNotDeducted(){
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Collections.singletonList(sole),45,45);
  PipeLayout.Pipe p=new PipeLayout.Pipe("Rohr",-.9,.2,.01,.1);
  FillNetQuantities.Result q=FillNetQuantities.calculate(g,layers(),Collections.singletonList(p),10);
  assertEquals(1,q.unresolved.size());
  assertEquals(20,q.total.get("Boden"),1e-9);
 }

 @Test public void differentPavementStacksDoNotDoubleCountSharedMaterials(){
  SteppedTrenchGeometry.Sole a=new SteppedTrenchGeometry.Sole(.4,1);
  SteppedTrenchGeometry.Sole b=new SteppedTrenchGeometry.Sole(.6,1.2);
  SteppedTrenchGeometry g=new SteppedTrenchGeometry(Arrays.asList(a,b),90,90);
  Map<String,List<FillLayerOrder.Layer>> stacks=new LinkedHashMap<>();
  stacks.put(a.id,Arrays.asList(new FillLayerOrder.Layer("sand","Sand",.3,false),
   new FillLayerOrder.Layer("rest","Boden",0,true),new FillLayerOrder.Layer("base","Schotter",.15,false),
   new FillLayerOrder.Layer("surface","Asphalt",.1,false)));
  stacks.put(b.id,Arrays.asList(new FillLayerOrder.Layer("sand","Sand",.4,false),
   new FillLayerOrder.Layer("rest","Boden",0,true),new FillLayerOrder.Layer("base","Schotter",.2,false),
   new FillLayerOrder.Layer("surface","Pflaster",.08,false)));
  FillMaterialQuantities.Result q=FillMaterialQuantities.calculate(g,stacks,10);
  assertEquals(3.6,q.total.get("Sand"),1e-9);
  assertEquals(4.92,q.total.get("Boden"),1e-9);
  assertEquals(1.8,q.total.get("Schotter"),1e-9);
  assertEquals(.4,q.total.get("Asphalt"),1e-9);
  assertEquals(.48,q.total.get("Pflaster"),1e-9);
  assertEquals(0,q.unassignedVolume,1e-9);
  assertEquals(g.volume(10),q.total.values().stream().mapToDouble(Double::doubleValue).sum(),1e-9);
  assertFalse(q.bySole.get(a.id).containsKey("Pflaster"));
  assertFalse(q.bySole.get(b.id).containsKey("Asphalt"));
 }
}
