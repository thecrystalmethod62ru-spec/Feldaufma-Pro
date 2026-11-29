package de.feldaufmass.pro;

import java.util.*;

/** Independent plan geometry in the same normalized coordinate system as RouteSketch.
 * Measured lengths are explicit; screen distances are not survey measurements.
 */
final class FreeUtilityGeometry {
 static final class Point {
  final double x,y;
  Point(double x,double y){
   if(!Double.isFinite(x)||!Double.isFinite(y))throw new IllegalArgumentException("Ungültiger Leitungspunkt");
   this.x=x;this.y=y;
  }
 }
 static final class Crossing {
  final int utilitySegment,routeSegment;
  final double utilityFraction,routeFraction;
  final Point point;
  Crossing(int u,int r,double uf,double rf,Point point){utilitySegment=u;routeSegment=r;utilityFraction=uf;routeFraction=rf;this.point=point;}
 }
 final List<Point> points;
 final List<Double> metres;
 FreeUtilityGeometry(List<Point> points,List<Double> metres){
  if(points.size()<2||metres.size()!=points.size()-1)throw new IllegalArgumentException("Mindestens zwei Leitungspunkte erforderlich");
  for(int i=1;i<points.size();i++){
   Point a=points.get(i-1),b=points.get(i);
   if(Math.hypot(b.x-a.x,b.y-a.y)<1e-10)throw new IllegalArgumentException("Doppelte Leitungspunkte");
  }
  for(double m:metres)if(!Double.isNaN(m)&&(!Double.isFinite(m)||m<=0))throw new IllegalArgumentException("Ungültiges Leitungsmaß");
  this.points=Collections.unmodifiableList(new ArrayList<>(points));this.metres=Collections.unmodifiableList(new ArrayList<>(metres));
 }
 static FreeUtilityGeometry unmeasured(List<Point> points){
  return new FreeUtilityGeometry(points,Collections.nCopies(points.size()-1,Double.NaN));
 }
 double length(){double n=0;for(double m:metres)n+=m;return n;}
 FreeUtilityGeometry movePoint(int index,Point p){
  List<Point> next=new ArrayList<>(points);next.set(index,p);
  // A plan edit invalidates adjacent surveyed segment lengths until confirmed again.
  List<Double> lengths=new ArrayList<>(metres);
  if(index>0)lengths.set(index-1,Double.NaN);
  if(index<lengths.size())lengths.set(index,Double.NaN);
  return new FreeUtilityGeometry(next,lengths);
 }
 FreeUtilityGeometry measure(int segment,double length){
  if(!Double.isFinite(length)||length<=0)throw new IllegalArgumentException("Positives Leitungsmaß erforderlich");
  List<Double> next=new ArrayList<>(metres);next.set(segment,length);return new FreeUtilityGeometry(points,next);
 }
 private static double cross(double ax,double ay,double bx,double by){return ax*by-ay*bx;}
 List<Crossing> crossings(List<Point> route){
  List<Crossing> result=new ArrayList<>();
  for(int i=0;i<points.size()-1;i++)for(int j=0;j<route.size()-1;j++){
   Point a=points.get(i),b=points.get(i+1),c=route.get(j),d=route.get(j+1);
   double ux=b.x-a.x,uy=b.y-a.y,vx=d.x-c.x,vy=d.y-c.y;
   double det=cross(ux,uy,vx,vy);
   if(Math.abs(det)<=1e-12*Math.hypot(ux,uy)*Math.hypot(vx,vy))continue;
   double t=cross(c.x-a.x,c.y-a.y,vx,vy)/det,s=cross(c.x-a.x,c.y-a.y,ux,uy)/det;
   if(t<0||t>1||s<0||s>1)continue;
   Point p=new Point(a.x+t*ux,a.y+t*uy);
   boolean duplicate=false;
   for(Crossing existing:result)if(Math.hypot(existing.point.x-p.x,existing.point.y-p.y)<1e-9&&Math.abs(existing.utilitySegment+existing.utilityFraction-i-t)<1e-8&&Math.abs(existing.routeSegment+existing.routeFraction-j-s)<1e-8){duplicate=true;break;}
   if(!duplicate)result.add(new Crossing(i,j,t,s,p));
  }
  return Collections.unmodifiableList(result);
 }
}
