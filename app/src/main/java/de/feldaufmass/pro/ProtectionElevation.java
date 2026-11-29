package de.feldaufmass.pro;

import java.util.List;

/** All coordinates in metres above the deepest trench datum. */
final class ProtectionElevation {
 private ProtectionElevation(){}
 static double raise(double center,double width,double underside,double thickness,double clearance,List<PipeLayout.Pipe> pipes,PipeLayout.Pipe owner){
  if(!Double.isFinite(center)||!Double.isFinite(width)||width<=0||!Double.isFinite(underside)||!Double.isFinite(thickness)||thickness<0||!Double.isFinite(clearance)||clearance<0)throw new IllegalArgumentException("Ungültige Schutzgeometrie");
  double left=center-width/2,right=center+width/2;
  for(int pass=0;pass<=pipes.size();pass++){
   double next=underside;
   for(PipeLayout.Pipe pipe:pipes){
    if(pipe==owner)continue;
    double radius=pipe.diameter/2,cy=pipe.centerHeight();
    double nx=Math.max(left,Math.min(right,pipe.offset));
    double ny=Math.max(underside,Math.min(underside+thickness,cy));
    if(Math.hypot(nx-pipe.offset,ny-cy)<radius-1e-9)
     next=Math.max(next,cy+radius+clearance);
   }
   if(next<=underside+1e-9)break;
   underside=next;
  }
  return underside;
 }
}
