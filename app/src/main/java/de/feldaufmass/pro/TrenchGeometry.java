package de.feldaufmass.pro;

/** Symmetric trench with angle measured from horizontal and width measured at the bottom. */
final class TrenchGeometry {
    static final double DEFAULT_ANGLE=90.0;
    private TrenchGeometry(){}
    static double sideRun(double depth,double angle){
        if(!Double.isFinite(depth)||depth<0||!Double.isFinite(angle)||angle<45||angle>90)
            throw new IllegalArgumentException("Ungültiger Böschungswinkel oder Tiefe");
        return angle==90?0:depth/Math.tan(Math.toRadians(angle));
    }
    static double topWidth(double bottomWidth,double depth,double angle){
        if(!Double.isFinite(bottomWidth)||bottomWidth<=0)throw new IllegalArgumentException("Ungültige Sohlbreite");
        double result=bottomWidth+2*sideRun(depth,angle);
        if(!Double.isFinite(result))throw new IllegalArgumentException("Breite außerhalb des Wertebereichs");
        return result;
    }
    static double area(double bottomWidth,double depth,double angle){
        double result=(bottomWidth+topWidth(bottomWidth,depth,angle))/2*depth;
        if(!Double.isFinite(result))throw new IllegalArgumentException("Fläche außerhalb des Wertebereichs");
        return result;
    }
    static double volume(double length,double bottomWidth,double depth,double angle){
        if(!Double.isFinite(length)||length<0)throw new IllegalArgumentException("Ungültige Länge");
        double result=length*area(bottomWidth,depth,angle);
        if(!Double.isFinite(result))throw new IllegalArgumentException("Volumen außerhalb des Wertebereichs");
        return result;
    }
}
