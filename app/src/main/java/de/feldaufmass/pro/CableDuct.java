package de.feldaufmass.pro;

import java.util.*;

/** A protective duct is an independent asset. Occupancy uses route stations in metres. */
final class CableDuct {
 final String id,material;
 final double outerDiameter,wall;
 final List<StationedUtility.Span> spans;
 final List<Occupancy> occupancy;
 static final class Occupancy {
  final String cableId;
  final double diameter,from,to;
  Occupancy(String cableId,double diameter,double from,double to){
   if(cableId==null||cableId.trim().isEmpty()||!Double.isFinite(diameter)||diameter<=0)throw new IllegalArgumentException("Ungültiges Kabel");
   new StationedUtility.Span(from,to);
   this.cableId=cableId;this.diameter=diameter;this.from=from;this.to=to;
  }
 }
 CableDuct(String id,String material,double outerDiameter,double wall,List<StationedUtility.Span> spans,List<Occupancy> occupancy){
  if(id==null||id.trim().isEmpty()||material==null||material.trim().isEmpty()||!Double.isFinite(outerDiameter)||!Double.isFinite(wall)||wall<=0||outerDiameter<=2*wall)throw new IllegalArgumentException("Ungültiges Kabelschutzrohr");
  this.id=id;this.material=material;this.outerDiameter=outerDiameter;this.wall=wall;
  this.spans=SharedProtectionSpans.union(spans);
  if(this.spans.isEmpty())throw new IllegalArgumentException("Schutzrohr ohne Stationierung");
  ArrayList<Occupancy> rows=new ArrayList<>(occupancy);
  for(Occupancy o:rows){
   if(o.diameter>innerDiameter()+1e-9)throw new IllegalArgumentException("Kabel größer als Innendurchmesser");
   boolean inside=false;for(StationedUtility.Span s:this.spans)if(o.from>=s.from&&o.to<=s.to){inside=true;break;}
   if(!inside)throw new IllegalArgumentException("Kabeleinzug außerhalb des Schutzrohrs");
  }
  for(int i=0;i<rows.size();i++)for(int j=0;j<i;j++){
   Occupancy a=rows.get(i),b=rows.get(j);
   if(a.cableId.equals(b.cableId)&&Math.max(a.from,b.from)<Math.min(a.to,b.to))throw new IllegalArgumentException("Doppelter Kabeleinzug");
  }
  this.occupancy=Collections.unmodifiableList(rows);
  TreeSet<Double> cuts=new TreeSet<>();
  for(Occupancy o:rows){cuts.add(o.from);cuts.add(o.to);}
  Double previous=null;
  for(double cut:cuts){
   if(previous!=null&&fillRatio(previous+(cut-previous)/2)>1+1e-9)throw new IllegalArgumentException("Rohrquerschnitt überbelegt");
   previous=cut;
  }
 }
 double innerDiameter(){return outerDiameter-2*wall;}
 double length(){return SharedProtectionSpans.length(spans);}
 double fillRatio(double station){
  double area=0;for(Occupancy o:occupancy)if(station>=o.from&&station<o.to)area+=o.diameter*o.diameter;
  return area/(innerDiameter()*innerDiameter());
 }
 CableDuct insert(StationedUtility cable,double diameter,double from,double to){
  if(!cable.cable||cable.freeGeometry!=null)throw new IllegalArgumentException("Stationiertes Kabel erforderlich");
  boolean inside=false;for(StationedUtility.Span s:cable.spans)if(from>=s.from&&to<=s.to){inside=true;break;}
  if(!inside)throw new IllegalArgumentException("Einzug außerhalb der Kabelstationierung");
  ArrayList<Occupancy> next=new ArrayList<>(occupancy);next.add(new Occupancy(cable.id,diameter,from,to));
  return new CableDuct(id,material,outerDiameter,wall,spans,next);
 }
 CableDuct removeCable(String cableId){
  ArrayList<Occupancy> next=new ArrayList<>();for(Occupancy o:occupancy)if(!o.cableId.equals(cableId))next.add(o);
  return new CableDuct(id,material,outerDiameter,wall,spans,next);
 }
}
