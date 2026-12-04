package de.feldaufmass.pro;

/** Rigid planar alignment of AR coordinates to normalized sketch coordinates. */
final class ArRouteAlignment {
 private final double originX, originZ, anchorX, anchorY, factor, cos, sin;

 ArRouteAlignment(double originX,double originZ,double anchorX,double anchorY,
                  double arScale,double metresPerUnit,double rotationRadians) {
  for(double v:new double[]{originX,originZ,anchorX,anchorY,arScale,metresPerUnit,rotationRadians})
   if(!Double.isFinite(v))throw new IllegalArgumentException("Ungültige Ausrichtung");
  if(arScale<=0||metresPerUnit<=0)throw new IllegalArgumentException("Maßstab fehlt");
  this.originX=originX;this.originZ=originZ;this.anchorX=anchorX;this.anchorY=anchorY;
  factor=arScale/metresPerUnit;
  if(!Double.isFinite(factor)||factor<=0)throw new IllegalArgumentException("Ungültiger Maßstab");
  cos=Math.cos(rotationRadians);sin=Math.sin(rotationRadians);
 }

 double[] map(double x,double z) {
  double[] p=mapUnbounded(x,z);
  if(p[0]<0||p[0]>1||p[1]<0||p[1]>1)throw new IllegalArgumentException("AR-Trasse außerhalb der Zeichenfläche");
  return p;
 }

 /** Map into sketch space before fitting the combined geometry to the viewport. */
 double[] mapUnbounded(double x,double z) {
  double dx=(x-originX)*factor,dz=(z-originZ)*factor;
  double u=anchorX+dx*cos-dz*sin,v=anchorY+dx*sin+dz*cos;
  if(!Double.isFinite(u)||!Double.isFinite(v))
   throw new IllegalArgumentException("AR-Trasse außerhalb der Zeichenfläche");
  return new double[]{u,v};
 }
}
