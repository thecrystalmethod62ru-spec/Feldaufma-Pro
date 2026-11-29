package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Bottom-to-top layer order, independent of rendering and pipe positions. */
final class FillLayerOrder {
 static final class Layer {
  final String id, material;
  final double thickness;
  final boolean automatic;
  Layer(String id,String material,double thickness,boolean automatic){
   if(id==null||id.trim().isEmpty()||material==null||material.trim().isEmpty()||!Double.isFinite(thickness)||thickness<0)
    throw new IllegalArgumentException("Ungültige Schicht");
   this.id=id;this.material=material;this.thickness=thickness;this.automatic=automatic;
  }
 }
 private FillLayerOrder(){}
 static List<Layer> resolve(List<Layer> input,double depth){
  if(!Double.isFinite(depth)||depth<=0)throw new IllegalArgumentException("Ungültige Grabentiefe");
  double fixed=0;int automatic=0;java.util.HashSet<String> ids=new java.util.HashSet<>();
  for(Layer l:input){
   if(!ids.add(l.id))throw new IllegalArgumentException("Doppelte Schicht-ID");
   if(l.automatic)automatic++;else fixed+=l.thickness;
  }
  if(automatic>1||fixed>depth+1e-9)throw new IllegalArgumentException("Schichtaufbau prüfen");
  List<Layer> result=new ArrayList<>();
  for(Layer l:input)result.add(l.automatic?new Layer(l.id,l.material,Math.max(0,depth-fixed),true):l);
  return Collections.unmodifiableList(result);
 }
 static List<Layer> move(List<Layer> rows,int from,int to){
  if(from<0||from>=rows.size()||to<0||to>=rows.size())throw new IllegalArgumentException("Ungültige Schichtposition");
  List<Layer> result=new ArrayList<>(rows);
  result.add(to,result.remove(from));
  return Collections.unmodifiableList(result);
 }
 static int hit(List<Layer> rows,double heightAboveSole){
  if(!Double.isFinite(heightAboveSole)||heightAboveSole<0)return -1;
  double cursor=0;
  for(int i=0;i<rows.size();i++){
   cursor+=rows.get(i).thickness;
   if(heightAboveSole<cursor)return i;
  }
  return -1;
 }
}
