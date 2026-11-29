package de.feldaufmass.pro;

import java.util.List;

/** Quantity calculation for individual utilities; shared protection is not yet merged. */
final class UtilityProtectionQuantities {
 final double bandMetres,plateMetres,plateArea;
 final long platePieces;
 final int unresolvedUtilities;
 private UtilityProtectionQuantities(double bandMetres,double plateMetres,double plateArea,long platePieces,int unresolvedUtilities){
  this.bandMetres=bandMetres;this.plateMetres=plateMetres;this.plateArea=plateArea;this.platePieces=platePieces;this.unresolvedUtilities=unresolvedUtilities;
 }
 static UtilityProtectionQuantities calculate(List<StationedUtility> utilities){
  double bands=0,plates=0,area=0;long pieces=0;int unresolved=0;
  for(StationedUtility u:utilities){
   UtilityProtection p=u.protection;
   if(p.bands==0&&p.plateRows==0)continue;
   if(u.status==StationedUtility.Status.RUECKBAU||u.status==StationedUtility.Status.AUSSER_BETRIEB)continue;
   double length=u.length();
   if(!Double.isFinite(length)){unresolved++;continue;}
   bands+=p.bandMetres(length);plates+=p.plateMetres(length);area+=p.plateArea(length);
   long count=u.freeGeometry==null?p.platePieces(u.spans):Math.multiplyExact((long)p.plateRows,(long)Math.ceil(length/p.plateLength-1e-10));
   pieces=Math.addExact(pieces,count);
  }
  return new UtilityProtectionQuantities(bands,plates,area,pieces,unresolved);
 }
}
