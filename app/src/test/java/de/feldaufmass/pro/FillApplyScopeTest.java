package de.feldaufmass.pro;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class FillApplyScopeTest {
 private Map<String,Double> depths(){
  Map<String,Double> d=new LinkedHashMap<>();
  d.put("A1",1.0);d.put("A2",1.2);d.put("A3",.2);return d;
 }
 private List<FillLayerOrder.Layer> template(){
  return Arrays.asList(new FillLayerOrder.Layer("sand","Sand",.4,false),new FillLayerOrder.Layer("rest","Verfüllboden",0,true));
 }
 @Test public void currentOnly(){
  Map<String,List<FillLayerOrder.Layer>> r=FillApplyScope.plan(FillApplyScope.Scope.CURRENT,"A1",null,depths(),template());
  assertEquals(Collections.singleton("A1"),r.keySet());assertEquals(.6,r.get("A1").get(1).thickness,1e-9);
 }
 @Test public void selectedDepths(){
  Map<String,List<FillLayerOrder.Layer>> r=FillApplyScope.plan(FillApplyScope.Scope.SELECTED,"A1",new LinkedHashSet<>(Arrays.asList("A1","A2")),depths(),template());
  assertEquals(2,r.size());assertEquals(.8,r.get("A2").get(1).thickness,1e-9);
 }
 @Test(expected=IllegalArgumentException.class) public void allRejectsShallowSection(){
  FillApplyScope.plan(FillApplyScope.Scope.ALL,"A1",null,depths(),template());
 }
 @Test(expected=IllegalArgumentException.class) public void emptySelectionRejected(){
  FillApplyScope.plan(FillApplyScope.Scope.SELECTED,"A1",Collections.emptySet(),depths(),template());
 }
}
