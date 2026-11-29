package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.List;

public class StandardFillTest {
 @Test public void asphaltProfile(){
  List<StandardFill.Layer> layers=StandardFill.calculate(1,.2,true,.1,.1,.3,.15,.15);
  assertEquals(6,layers.size());
  assertEquals("Verfüllboden",layers.get(2).material);
  assertEquals(.1,layers.get(2).thickness,1e-9);
  assertEquals(1,layers.stream().mapToDouble(l->l.thickness).sum(),1e-9);
 }
 @Test public void unpavedProfile(){
  List<StandardFill.Layer> layers=StandardFill.calculate(1,.2,false,0,.1,.3,.15,.15);
  assertEquals(3,layers.size());
  assertEquals(.5,layers.get(2).thickness,1e-9);
 }
 @Test(expected=IllegalArgumentException.class) public void insufficientDepth(){
  StandardFill.calculate(.6,.2,true,.1,.1,.3,.15,.15);
 }
}
