package de.feldaufmass.pro;

import java.util.*;

/** Validates every target before returning a batch for persistence. */
final class FillApplyScope {
 enum Scope { CURRENT, ALL, SELECTED }
 private FillApplyScope(){}
 static Map<String,List<FillLayerOrder.Layer>> plan(Scope scope,String current,
    Set<String> selected,Map<String,Double> depths,List<FillLayerOrder.Layer> template){
  if(scope==null||depths==null||template==null)throw new IllegalArgumentException("Schichtaufbau fehlt");
  Set<String> targets=new LinkedHashSet<>();
  switch(scope){
   case CURRENT: targets.add(current);break;
   case ALL: targets.addAll(depths.keySet());break;
   case SELECTED: if(selected!=null)targets.addAll(selected);break;
  }
  if(targets.isEmpty())throw new IllegalArgumentException("Keine Abschnitte ausgewählt");
  Map<String,List<FillLayerOrder.Layer>> result=new LinkedHashMap<>();
  for(String id:targets){
   Double depth=depths.get(id);
   if(id==null||depth==null)throw new IllegalArgumentException("Abschnitt fehlt: "+id);
   try{result.put(id,FillLayerOrder.resolve(template,depth));}
   catch(IllegalArgumentException ex){throw new IllegalArgumentException(id+": "+ex.getMessage(),ex);}
  }
  return Collections.unmodifiableMap(result);
 }
}
