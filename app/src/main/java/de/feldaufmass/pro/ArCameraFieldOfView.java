package de.feldaufmass.pro;

/** Rectilinear angle between image-edge rays; not a lens marketing specification. */
final class ArCameraFieldOfView {
    private ArCameraFieldOfView(){}
    static double degrees(double size,double focal,double center){
        if(!Double.isFinite(size)||!Double.isFinite(focal)||!Double.isFinite(center)
                ||size<=0||focal<=0||center<0||center>size)return Double.NaN;
        return Math.toDegrees(Math.atan(center/focal)+Math.atan((size-center)/focal));
    }
}
