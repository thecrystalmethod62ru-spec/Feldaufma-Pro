package de.feldaufmass.pro;

import java.util.*;

/** Gross geometric quantities, before deduction of utilities.
 * The outer slope follows its adjacent sole; internal transitions follow the
 * deeper adjacent sole, with horizontal layer elevations extended into that zone.
 */
final class FillMaterialQuantities {
 static final class Result {
  final Map<String,Map<String,Double>> bySole=new LinkedHashMap<>();
  final Map<String,Double> total=new LinkedHashMap<>();
  double unassignedVolume;
 }
 private FillMaterialQuantities(){}
 // Integral of the width of a trapezoid with linearly varying bottom depth.
 static double areaAboveDepth(double width,double d0,double d1,double z){
  double low=Math.min(d0,d1),high=Math.max(d0,d1);
  if(z>=high)return 0;
  if(z<=low)return width*((low+high)/2-z);
  return width*(high-z)*(high-z)/(2*(high-low));
 }
 static Result calculate(SteppedTrenchGeometry g,Map<String,List<FillLayerOrder.Layer>> stacks,double length){
  List<SteppedTrenchGeometry.SoleQuantity> soleQuantities=g.quantities(length);
  Result result=new Result();
  for(int i=0;i<g.soles.size();i++){
   SteppedTrenchGeometry.Sole sole=g.soles.get(i);
   List<FillLayerOrder.Layer> source=stacks.get(sole.id);
   Map<String,Double> quantities=new LinkedHashMap<>();
   result.bySole.put(sole.id,quantities);
   double assigned=0,cursor=sole.depth;
   if(source!=null)for(FillLayerOrder.Layer layer:FillLayerOrder.resolve(source,sole.depth)){
    double upper=Math.max(0,cursor-layer.thickness);
    double area=sole.width*(cursor-upper);
    if(i==0)area+=band(g.leftRun(),0,sole.depth,upper,cursor);
    if(i==g.soles.size()-1)area+=band(g.rightRun(),sole.depth,0,upper,cursor);
    if(i>0&&sole.depth>g.soles.get(i-1).depth)area+=band(g.transitionRun(i-1),g.soles.get(i-1).depth,sole.depth,upper,cursor);
    if(i+1<g.soles.size()&&sole.depth>=g.soles.get(i+1).depth)area+=band(g.transitionRun(i),sole.depth,g.soles.get(i+1).depth,upper,cursor);
    double volume=area*length;
    if(volume>0){quantities.merge(layer.material,volume,Double::sum);result.total.merge(layer.material,volume,Double::sum);}
    assigned+=volume;cursor=upper;
   }
   result.unassignedVolume+=Math.max(0,soleQuantities.get(i).totalVolume-assigned);
  }
  return result;
 }
 private static double band(double width,double d0,double d1,double upper,double lower){
  return Math.max(0,areaAboveDepth(width,d0,d1,upper)-areaAboveDepth(width,d0,d1,lower));
 }
}
