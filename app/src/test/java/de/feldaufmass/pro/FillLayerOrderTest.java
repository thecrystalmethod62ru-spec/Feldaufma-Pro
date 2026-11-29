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
}
