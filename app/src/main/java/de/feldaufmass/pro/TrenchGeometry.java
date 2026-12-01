package de.feldaufmass.pro;

/** Trench with angle measured from horizontal and width measured at the bottom. */
final class TrenchGeometry {
    static final double DEFAULT_ANGLE=90.0;
    private TrenchGeometry(){}
    static double sideRun(double depth,double angle){
        if(!Double.isFinite(depth)||depth<0||!Double.isFinite(angle)||angle<45||angle>90)
            throw new IllegalArgumentException("Ungültiger Böschungswinkel oder Tiefe");
        return angle==90?0:depth/Math.tan(Math.toRadians(angle));
    }
    static double topWidth(double bottomWidth,double depth,double angle){
        return topWidth(bottomWidth,depth,angle,angle);
    }
    static double topWidth(double bottomWidth,double depth,double leftAngle,double rightAngle){
        if(!Double.isFinite(bottomWidth)||bottomWidth<=0)throw new IllegalArgumentException("Ungültige Sohlbreite");
        double result=bottomWidth+sideRun(depth,leftAngle)+sideRun(depth,rightAngle);
        if(!Double.isFinite(result))throw new IllegalArgumentException("Breite außerhalb des Wertebereichs");
        return result;
    }
    static double area(double bottomWidth,double depth,double angle){
        return area(bottomWidth,depth,angle,angle);
    }
    static double area(double bottomWidth,double depth,double leftAngle,double rightAngle){
        double result=(bottomWidth+topWidth(bottomWidth,depth,leftAngle,rightAngle))/2*depth;
        if(!Double.isFinite(result))throw new IllegalArgumentException("Fläche außerhalb des Wertebereichs");
        return result;
    }
    static double volume(double length,double bottomWidth,double depth,double angle){
        return volume(length,bottomWidth,depth,angle,angle);
    }
    static double volume(double length,double bottomWidth,double depth,double leftAngle,double rightAngle){
        if(!Double.isFinite(length)||length<0)throw new IllegalArgumentException("Ungültige Länge");
        double result=length*area(bottomWidth,depth,leftAngle,rightAngle);
        if(!Double.isFinite(result))throw new IllegalArgumentException("Volumen außerhalb des Wertebereichs");
        return result;
    }
}
