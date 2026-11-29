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
 static double below(double r,double y){
  if(y<=-r)return 0;
  if(y>=r)return Math.PI*r*r;
  return r*r*(Math.asin(y/r)+Math.PI/2)+y*Math.sqrt(Math.max(0,r*r-y*y));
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
   SteppedTrenchGeometry.Sole owner=null;
   for(int j=0;j<g.soles.size();j++){
    SteppedTrenchGeometry.Sole s=g.soles.get(j);double start=g.soleStart(j);
    if((p.soleId==null||p.soleId.equals(s.id))&&x-r>=start-1e-9&&x+r<=start+s.width+1e-9&&axis-r>=-1e-9&&axis+r<=s.depth+1e-9){owner=s;break;}
   }
   if(owner==null||stacks.get(owner.id)==null||stacks.get(owner.id).isEmpty()){result.unresolved.add(p.name);continue;}
   List<FillLayerOrder.Layer> layers=FillLayerOrder.resolve(stacks.get(owner.id),owner.depth);
   double lower=owner.depth,covered=0;
   Map<String,Double> deductions=new LinkedHashMap<>();
   for(FillLayerOrder.Layer layer:layers){
    double upper=lower-layer.thickness;
    double area=Math.max(0,below(r,lower-axis)-below(r,upper-axis));
    deductions.merge(layer.material,area*length,Double::sum);covered+=area;lower=upper;
   }
   if(Math.abs(covered-Math.PI*r*r)>1e-9){result.unresolved.add(p.name);continue;}
   Map<String,Double> net=result.bySole.get(owner.id);
   for(Map.Entry<String,Double> e:deductions.entrySet())net.put(e.getKey(),Math.max(0,net.getOrDefault(e.getKey(),0.0)-e.getValue()));
  }
  for(Map<String,Double> values:result.bySole.values())for(Map.Entry<String,Double> e:values.entrySet())result.total.merge(e.getKey(),e.getValue(),Double::sum);
  return result;
 }
}
