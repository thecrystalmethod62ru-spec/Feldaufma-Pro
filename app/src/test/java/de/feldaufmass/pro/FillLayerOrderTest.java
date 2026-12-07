package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.List;

public class FillLayerOrderTest {
 private List<FillLayerOrder.Layer> rows(){
  return Arrays.asList(new FillLayerOrder.Layer("bed","Sand",.1,false),
   new FillLayerOrder.Layer("rest","Boden",0,true),
   new FillLayerOrder.Layer("fss","FSS",.15,false));
 }
 @Test public void remainingAndReorder(){
  List<FillLayerOrder.Layer> a=FillLayerOrder.resolve(rows(),1);
  assertEquals(.75,a.get(1).thickness,1e-9);
  List<FillLayerOrder.Layer> b=FillLayerOrder.move(a,2,1);
  assertEquals("fss",b.get(1).id);
  assertEquals("rest",b.get(2).id);
  assertEquals(.75,FillLayerOrder.resolve(b,1).get(2).thickness,1e-9);
  assertEquals("rest",a.get(1).id);
 }
 @Test public void hitLayer(){
  List<FillLayerOrder.Layer> a=FillLayerOrder.resolve(rows(),1);
  assertEquals(0,FillLayerOrder.hit(a,.05));
  assertEquals(1,FillLayerOrder.hit(a,.1));
  assertEquals(2,FillLayerOrder.hit(a,.95));
  assertEquals(-1,FillLayerOrder.hit(a,1.01));
 }
 @Test(expected=IllegalArgumentException.class) public void rejectsOverfill(){
  FillLayerOrder.resolve(rows(),.2);
 }

 @Test public void automaticSandRecalculatesAfterPipeMovement() throws Exception {
  org.json.JSONObject row=new org.json.JSONObject().put("width",.6).put("depth",1.3);
  SteppedTrenchGeometry g=SteppedProfileCodec.read(row);
  List<FillLayerOrder.Layer> source=Arrays.asList(
   new FillLayerOrder.Layer("bed","Sandbettung",.1,false),
   new FillLayerOrder.Layer("sandCoverAuto","Sandabdeckung",.3,false),
   new FillLayerOrder.Layer("rest","Verfüllboden",0,true),
   new FillLayerOrder.Layer("asphalt","Asphalt",.1,false));
  row.put("pipes",PipeLayoutStore.encode(java.util.Collections.singletonList(new PipeLayout.Pipe("DN200",0,.2,.01,.1))));
  List<FillLayerOrder.Layer> initial=FillSectionCodec.resolveForSole(row,g,g.soles.get(0),source);
  assertEquals(.35,initial.get(1).thickness,1e-9);
  row.put("pipes",PipeLayoutStore.encode(java.util.Collections.singletonList(new PipeLayout.Pipe("DN200",0,.2,.01,.3))));
  List<FillLayerOrder.Layer> moved=FillSectionCodec.resolveForSole(row,g,g.soles.get(0),initial);
  assertEquals(.55,moved.get(1).thickness,1e-9);
  assertEquals(.55,moved.get(2).thickness,1e-9);
  assertEquals(.1,moved.get(0).thickness,1e-9);
  assertEquals(.1,moved.get(3).thickness,1e-9);
 }
 @Test public void partiallyMigratedLegacyStackSurvivesGeometryReconciliation() throws Exception {
  org.json.JSONObject row=new org.json.JSONObject().put("width",.4).put("depth",1)
   .put(FillSectionCodec.KEY,FillSectionCodec.encode(rows()))
   .put(FillSectionCodec.SOLE_KEY,new org.json.JSONObject());
  FillSectionCodec.reconcileGeometry(row);
  String id=SteppedProfileCodec.read(row).soles.get(0).id;
  assertEquals(.75,FillSectionCodec.readSole(row,id).get(1).thickness,1e-9);
  row.put("depth",1.2);
  FillSectionCodec.reconcileGeometry(row);
  assertEquals(.95,FillSectionCodec.readSole(row,id).get(1).thickness,1e-9);
  assertEquals(.95,FillSectionCodec.read(row).get(1).thickness,1e-9);
 }
}
