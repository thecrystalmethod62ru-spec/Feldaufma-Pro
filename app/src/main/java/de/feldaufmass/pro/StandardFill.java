package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Thicknesses in metres; bottom-to-top layers. Project defaults, not normative values. */
final class StandardFill {
 static final double DEFAULT_BEDDING=.10, DEFAULT_COVER=.30, DEFAULT_STS=.15, DEFAULT_FSS=.15;
 static final class Layer {
  final String material;
  final double thickness;
  Layer(String material,double thickness){this.material=material;this.thickness=thickness;}
 }
 private StandardFill(){}
 static List<Layer> calculate(double depth,double crownAboveSole,boolean asphalt,double asphaltThickness,
                              double bedding,double cover,double sts,double fss){
  for(double v:new double[]{depth,crownAboveSole,asphaltThickness,bedding,cover,sts,fss})
   if(!Double.isFinite(v)||v<0)throw new IllegalArgumentException("Ungültige Schichtdicke");
  if(depth<=0)throw new IllegalArgumentException("Grabentiefe muss positiv sein");
  if(crownAboveSole>0&&crownAboveSole<bedding-1e-9)
   throw new IllegalArgumentException("Leitung liegt innerhalb der Bettung");
  double zone=Math.max(0,crownAboveSole-bedding)+cover;
  double rest=depth-bedding-zone-(asphalt?asphaltThickness+sts+fss:0);
  if(!Double.isFinite(rest)||rest< -1e-9)throw new IllegalArgumentException("Schichtaufbau überschreitet Grabentiefe");
  List<Layer> layers=new ArrayList<>();
  add(layers,"Sandbettung",bedding);
  add(layers,"Leitungszone – Sand",zone);
  add(layers,"Verfüllboden",Math.max(0,rest));
  if(asphalt){add(layers,"Frostschutzschicht",fss);add(layers,"Schottertragschicht",sts);add(layers,"Asphalt",asphaltThickness);}
  return Collections.unmodifiableList(layers);
 }
 private static void add(List<Layer> rows,String name,double thickness){if(thickness>1e-9)rows.add(new Layer(name,thickness));}
}
