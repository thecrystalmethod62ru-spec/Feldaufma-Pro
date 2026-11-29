package de.feldaufmass.pro;
import java.util.*;

/** Geometric net volume for constant cross-section utilities, not contractual deduction rules. */
final class FillNetQuantities {
 static final class Result {
  final Map<String,Map<String,Double>> bySole=new LinkedHashMap<>();
  final Map<String,Double> total=new LinkedHashMap<>();
  final List<String> unresolved=new ArrayList<>();
 }
 private FillNetQuantities(){}
 /** Partition at actual utility start/end stations; each slice uses its active cross-section. */
 static Result calculateStationed(SteppedTrenchGeometry g,Map<String,List<FillLayerOrder.Layer>> stacks,List<PipeLayout.Pipe> pipes,double from,double to,List<StationedUtility> utilities){
  new StationedUtility.Span(from,to);
  Map<String,StationedUtility> lookup=new LinkedHashMap<>();
  for(StationedUtility u:utilities)if(lookup.put(u.id,u)!=null)throw new IllegalArgumentException("Doppelte Leitungs-ID");
  Result result=new Result();
  Set<String> warnings=new LinkedHashSet<>();
  for(StationedUtility.ProfileInterval slice:StationedUtility.profiles(from,to,utilities)){
   List<PipeLayout.Pipe> active=new ArrayList<>();
   Set<String> linked=new HashSet<>();
   for(PipeLayout.Pipe p:pipes){
    if(p.utilityId==null){active.add(p);continue;}
    StationedUtility u=lookup.get(p.utilityId);
    if(u==null||u.freeGeometry!=null){warnings.add(p.name);continue;}
    if(u.status==StationedUtility.Status.RUECKBAU)continue;
    if(!slice.utilityIds.contains(u.id))continue;
    if(!linked.add(u.id)){warnings.add(p.name);continue;}
    active.add(p.withUtilityId(null));
   }
   for(String id:slice.utilityIds){
    StationedUtility u=lookup.get(id);
    if(u.status!=StationedUtility.Status.RUECKBAU&&!linked.contains(id))warnings.add(u.name+" (Profilzuordnung fehlt)");
   }
   Result part=calculate(g,stacks,active,slice.to-slice.from);
   warnings.addAll(part.unresolved);
   for(Map.Entry<String,Map<String,Double>> e:part.bySole.entrySet()){
    Map<String,Double> values=result.bySole.computeIfAbsent(e.getKey(),k->new LinkedHashMap<>());
    for(Map.Entry<String,Double> v:e.getValue().entrySet())values.merge(v.getKey(),v.getValue(),Double::sum);
   }
   for(Map.Entry<String,Double> e:part.total.entrySet())result.total.merge(e.getKey(),e.getValue(),Double::sum);
  }
  result.unresolved.addAll(warnings);
  return result;
 }

 static double below(double r,double y){
  if(y<=-r)return 0;
  if(y>=r)return Math.PI*r*r;
  return r*r*(Math.asin(y/r)+Math.PI/2)+y*Math.sqrt(Math.max(0,r*r-y*y));
 }
 /** Exact area of a disk clipped to an axis-aligned rectangle, by quadrant symmetry. */
 static double rectangleCircle(double r,double l,double h,double t,double b){
  return Math.max(0,signedQuadrant(r,h,b)-signedQuadrant(r,l,b)-signedQuadrant(r,h,t)+signedQuadrant(r,l,t));
 }
 private static double signedQuadrant(double r,double x,double y){
  double a=Math.min(r,Math.abs(x)),b=Math.min(r,Math.abs(y));
  double split=Math.min(a,Math.sqrt(Math.max(0,r*r-b*b)));
  double area=split*b+(below(r,a)-below(r,split))/2;
  return Math.signum(x)*Math.signum(y)*area;
 }
 static Result calculate(SteppedTrenchGeometry g,Map<String,List<FillLayerOrder.Layer>> stacks,List<PipeLayout.Pipe> pipes,double length){
  FillMaterialQuantities.Result gross=FillMaterialQuantities.calculate(g,stacks,length);
  Result result=new Result();
  for(Map.Entry<String,Map<String,Double>> e:gross.bySole.entrySet())result.bySole.put(e.getKey(),new LinkedHashMap<>(e.getValue()));
  for(int i=0;i<pipes.size();i++){
   PipeLayout.Pipe p=pipes.get(i);double r=p.diameter/2,axis=g.maxDepth()-p.centerHeight(),x=p.offset+g.bottomWidth()/2;
   boolean overlap=false;
   for(int j=0;j<pipes.size();j++)if(i!=j){
    PipeLayout.Pipe q=pipes.get(j);
    if(Math.hypot(p.offset-q.offset,p.centerHeight()-q.centerHeight())<(p.diameter+q.diameter)/2-1e-9)overlap=true;
   }
   if(overlap||p.utilityId!=null){result.unresolved.add(p.name);continue;}
   // Integrate circular displacement in each rectangular sole band.
   // Preserve conservative warnings for slopes, unfilled areas and invalid assignments.
   Map<String,Map<String,Double>> deductions=new LinkedHashMap<>();
   double covered=0;
   boolean knownSole=p.soleId==null;
   for(int j=0;j<g.soles.size();j++){
    SteppedTrenchGeometry.Sole s=g.soles.get(j);
    if(s.id.equals(p.soleId))knownSole=true;
    double left=g.soleStart(j)-x,right=left+s.width;
    if(right<=-r||left>=r)continue;
    List<FillLayerOrder.Layer> source=stacks.get(s.id);
    if(source==null||source.isEmpty())continue;
    double lower=s.depth;
    for(FillLayerOrder.Layer layer:FillLayerOrder.resolve(source,s.depth)){
     double upper=Math.max(0,lower-layer.thickness);
     double area=rectangleCircle(r,left,right,upper-axis,lower-axis);
     if(area>0){
      deductions.computeIfAbsent(s.id,k->new LinkedHashMap<>()).merge(layer.material,area*length,Double::sum);
      covered+=area;
     }
     lower=upper;
    }
   }
   if(!knownSole||Math.abs(covered-Math.PI*r*r)>Math.max(1e-12,Math.PI*r*r*1e-8)){result.unresolved.add(p.name);continue;}
   for(Map.Entry<String,Map<String,Double>> d:deductions.entrySet()){
    Map<String,Double> net=result.bySole.get(d.getKey());
    for(Map.Entry<String,Double> e:d.getValue().entrySet())net.put(e.getKey(),Math.max(0,net.getOrDefault(e.getKey(),0.0)-e.getValue()));
   }
  }
  for(Map<String,Double> values:result.bySole.values())for(Map.Entry<String,Double> e:values.entrySet())result.total.merge(e.getKey(),e.getValue(),Double::sum);
  return result;
 }
}
