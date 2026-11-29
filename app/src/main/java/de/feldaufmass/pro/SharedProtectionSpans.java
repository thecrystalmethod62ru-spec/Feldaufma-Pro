package de.feldaufmass.pro;
import java.util.*;

/** Merge overlapping or touching coverage intervals for one explicitly shared protection group. */
final class SharedProtectionSpans {
 private SharedProtectionSpans(){}
 static List<StationedUtility.Span> union(List<StationedUtility.Span> spans){
  List<StationedUtility.Span> sorted=new ArrayList<>(spans);
  sorted.sort(Comparator.comparingDouble(s->s.from));
  List<StationedUtility.Span> result=new ArrayList<>();
  for(StationedUtility.Span s:sorted){
   if(result.isEmpty()){result.add(s);continue;}
   int i=result.size()-1;
   StationedUtility.Span previous=result.get(i);
   if(s.from<=previous.to)result.set(i,new StationedUtility.Span(previous.from,Math.max(previous.to,s.to)));
   else result.add(s);
  }
  return Collections.unmodifiableList(result);
 }
 static double length(List<StationedUtility.Span> spans){
  double length=0;for(StationedUtility.Span s:union(spans))length+=s.to-s.from;return length;
 }
}
