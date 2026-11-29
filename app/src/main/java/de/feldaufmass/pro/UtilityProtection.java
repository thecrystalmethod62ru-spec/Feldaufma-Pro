package de.feldaufmass.pro;

/** Project defaults, not normative installation requirements. Dimensions in metres. */
final class UtilityProtection {
 final int bands,plateRows;
 final double bandWidth,plateWidth,plateLength,plateThickness,bandClearance,plateClearance,bandOffset,plateOffset;
 UtilityProtection(int bands,int plateRows,double bandWidth,double plateWidth,double plateLength,double plateThickness,double bandClearance,double plateClearance,double bandOffset,double plateOffset){
  if(bands<0||plateRows<0||bands>100||plateRows>100)throw new IllegalArgumentException("Ungültige Anzahl Schutzstreifen");
  this.bands=bands;this.plateRows=plateRows;
  this.bandWidth=positive(bandWidth);this.plateWidth=positive(plateWidth);this.plateLength=positive(plateLength);this.plateThickness=positive(plateThickness);
  this.bandClearance=nonnegative(bandClearance);this.plateClearance=nonnegative(plateClearance);
  if(!Double.isFinite(bandOffset)||!Double.isFinite(plateOffset))throw new IllegalArgumentException("Ungültiger Versatz");
  this.bandOffset=bandOffset;this.plateOffset=plateOffset;
 }
 private static double positive(double v){if(!Double.isFinite(v)||v<=0)throw new IllegalArgumentException("Positive Abmessung erforderlich");return v;}
 private static double nonnegative(double v){if(!Double.isFinite(v)||v<0)throw new IllegalArgumentException("Ungültiger Abstand");return v;}
 static UtilityProtection defaults(boolean cable,String group,boolean newInstallation){
  boolean plates=false;
  if(cable&&group!=null&&group.trim().endsWith(" kV")){
   try{plates=Double.parseDouble(group.trim().replace(" kV","").replace(',','.'))>=10;}catch(NumberFormatException ignored){}
  }
  return new UtilityProtection(newInstallation?1:0,newInstallation&&plates?1:0,.30,.25,.50,.05,.30,.10,0,0);
 }
 double bandMetres(double length){return bands*nonnegative(length);}
 double plateMetres(double length){return plateRows*nonnegative(length);}
 double plateArea(double length){return plateMetres(length)*plateWidth;}
 long platePieces(java.util.List<StationedUtility.Span> spans){
  long total=0;
  for(StationedUtility.Span s:spans)total=Math.addExact(total,Math.multiplyExact((long)plateRows,(long)Math.ceil((s.to-s.from)/plateLength-1e-10)));
  return total;
 }
 UtilityProtection withCounts(int bandCount,int rowCount){
  return new UtilityProtection(bandCount,rowCount,bandWidth,plateWidth,plateLength,plateThickness,bandClearance,plateClearance,bandOffset,plateOffset);
 }
}
