package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Ordered adjacent horizontal soles, measured from left to right at a common surface datum.
 * Internal transitions are vertical in this model; outer walls may slope independently.
 */
final class SteppedTrenchGeometry {
    static final class Sole {
        final double width, depth;
        Sole(double width,double depth){
            if(!Double.isFinite(width)||width<=0||!Double.isFinite(depth)||depth<=0)
                throw new IllegalArgumentException("Ungültige Sohlenmaße");
            this.width=width;this.depth=depth;
        }
    }
    final List<Sole> soles;
    final double leftAngle,rightAngle;
    SteppedTrenchGeometry(List<Sole> soles,double leftAngle,double rightAngle){
        if(soles==null||soles.isEmpty()||soles.contains(null))throw new IllegalArgumentException("Mindestens eine Sohle erforderlich");
        this.soles=Collections.unmodifiableList(new ArrayList<>(soles));
        TrenchGeometry.sideRun(0,leftAngle);TrenchGeometry.sideRun(0,rightAngle);
        this.leftAngle=leftAngle;this.rightAngle=rightAngle;
        if(!Double.isFinite(bottomWidth())||!Double.isFinite(topWidth())||!Double.isFinite(area()))
            throw new IllegalArgumentException("Profil außerhalb des Wertebereichs");
    }
    double bottomWidth(){double sum=0;for(Sole s:soles)sum+=s.width;return sum;}
    double maxDepth(){double max=0;for(Sole s:soles)max=Math.max(max,s.depth);return max;}
    double leftRun(){return TrenchGeometry.sideRun(soles.get(0).depth,leftAngle);}
    double rightRun(){return TrenchGeometry.sideRun(soles.get(soles.size()-1).depth,rightAngle);}
    double topWidth(){return bottomWidth()+leftRun()+rightRun();}
    double area(){
        double sum=0;for(Sole s:soles)sum+=s.width*s.depth;
        return sum+leftRun()*soles.get(0).depth/2+rightRun()*soles.get(soles.size()-1).depth/2;
    }
    double volume(double length){
        if(!Double.isFinite(length)||length<0||!Double.isFinite(length*area()))throw new IllegalArgumentException("Ungültige Länge oder Menge");
        return length*area();
    }
    /** Polygon in metres: x from left bottom edge, y positive downward. */
    List<double[]> outline(){
        List<double[]> points=new ArrayList<>();
        points.add(new double[]{-leftRun(),0});
        double x=0;
        for(Sole s:soles){
            points.add(new double[]{x,s.depth});x+=s.width;points.add(new double[]{x,s.depth});
        }
        points.add(new double[]{x+rightRun(),0});
        return points;
    }
}
