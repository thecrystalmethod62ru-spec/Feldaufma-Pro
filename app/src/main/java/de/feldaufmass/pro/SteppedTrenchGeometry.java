package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Ordered adjacent horizontal soles, measured from left to right at a common surface datum.
 * Internal sloped transitions occupy additional horizontal width; horizontal sole widths remain unchanged.
 */
final class SteppedTrenchGeometry {
    static final class Sole {
        final String id;
        final double width, depth, bedding;
        Sole(double width,double depth){this(width,depth,0);}
        Sole(double width,double depth,double bedding){this(java.util.UUID.randomUUID().toString(),width,depth,bedding);}
        Sole(String id,double width,double depth,double bedding){
            if(id==null||id.trim().isEmpty())throw new IllegalArgumentException("Ungültige Sohlen-ID");
            this.id=id;
            if(!Double.isFinite(width)||width<=0||!Double.isFinite(depth)||depth<=0)
                throw new IllegalArgumentException("Ungültige Sohlenmaße");
            if(!Double.isFinite(bedding)||bedding<0||bedding>depth)throw new IllegalArgumentException("Ungültige Bettungsstärke");
            this.width=width;this.depth=depth;this.bedding=bedding;
        }
    }
    final List<Sole> soles;
    final double leftAngle,rightAngle;
    final List<Double> transitionAngles;
    SteppedTrenchGeometry(List<Sole> soles,double leftAngle,double rightAngle){
        this(soles,leftAngle,rightAngle,Collections.nCopies(Math.max(0,soles==null?0:soles.size()-1),90.0));
    }
    SteppedTrenchGeometry(List<Sole> soles,double leftAngle,double rightAngle,List<Double> transitions){
        if(soles==null||soles.isEmpty()||soles.contains(null))throw new IllegalArgumentException("Mindestens eine Sohle erforderlich");
        java.util.HashSet<String> ids=new java.util.HashSet<>();
        for(Sole sole:soles)if(!ids.add(sole.id))throw new IllegalArgumentException("Doppelte Sohlen-ID");
        this.soles=Collections.unmodifiableList(new ArrayList<>(soles));
        TrenchGeometry.sideRun(0,leftAngle);TrenchGeometry.sideRun(0,rightAngle);
        this.leftAngle=leftAngle;this.rightAngle=rightAngle;
        if(transitions==null||transitions.size()!=soles.size()-1)throw new IllegalArgumentException("Ungültige Stufenübergänge");
        for(Double angle:transitions){if(angle==null)throw new IllegalArgumentException("Ungültiger Übergangswinkel");TrenchGeometry.sideRun(0,angle);}
        this.transitionAngles=Collections.unmodifiableList(new ArrayList<>(transitions));
        if(!Double.isFinite(bottomWidth())||!Double.isFinite(topWidth())||!Double.isFinite(area()))
            throw new IllegalArgumentException("Profil außerhalb des Wertebereichs");
    }
    double transitionRun(int i){return TrenchGeometry.sideRun(Math.abs(soles.get(i+1).depth-soles.get(i).depth),transitionAngles.get(i));}
    double bottomWidth(){double sum=0;for(Sole s:soles)sum+=s.width;for(int i=0;i<transitionAngles.size();i++)sum+=transitionRun(i);return sum;}
    double horizontalSoleWidth(){double sum=0;for(Sole s:soles)sum+=s.width;return sum;}
    double soleStart(int i){double x=0;for(int j=0;j<i;j++)x+=soles.get(j).width+transitionRun(j);return x;}
    double transitionArea(int i){return transitionRun(i)*(soles.get(i).depth/2+soles.get(i+1).depth/2);}
    double maxDepth(){double max=0;for(Sole s:soles)max=Math.max(max,s.depth);return max;}
    double leftRun(){return TrenchGeometry.sideRun(soles.get(0).depth,leftAngle);}
    double rightRun(){return TrenchGeometry.sideRun(soles.get(soles.size()-1).depth,rightAngle);}
    double topWidth(){return bottomWidth()+leftRun()+rightRun();}
    double area(){
        double sum=0;for(Sole s:soles)sum+=s.width*s.depth;
        for(int i=0;i<transitionAngles.size();i++)sum+=transitionArea(i);
        return sum+leftRun()*soles.get(0).depth/2+rightRun()*soles.get(soles.size()-1).depth/2;
    }
    double volume(double length){
        if(!Double.isFinite(length)||length<0||!Double.isFinite(length*area()))throw new IllegalArgumentException("Ungültige Länge oder Menge");
        return length*area();
    }
    static final class SoleQuantity {
        final int index;
        final double depth,width,length,soleArea,coreVolume,outerSlopeVolume,transitionVolume,totalVolume,beddingVolume;
        SoleQuantity(int index,Sole sole,double length,double slopeArea,double transitionArea){
            this.index=index;this.depth=sole.depth;this.width=sole.width;this.length=length;
            soleArea=length*width;coreVolume=soleArea*depth;outerSlopeVolume=length*slopeArea;
            transitionVolume=length*transitionArea;totalVolume=coreVolume+outerSlopeVolume+transitionVolume;beddingVolume=soleArea*sole.bedding;
        }
    }
    /** Each transition is assigned once, to its deeper adjacent sole. */
    List<SoleQuantity> quantities(double length){
        volume(length);
        List<SoleQuantity> result=new ArrayList<>();
        for(int i=0;i<soles.size();i++){
            Sole sole=soles.get(i);double slopeArea=0;
            if(i==0)slopeArea+=leftRun()*sole.depth/2;
            if(i==soles.size()-1)slopeArea+=rightRun()*sole.depth/2;
            double transition=0;
            if(i>0&&sole.depth>soles.get(i-1).depth)transition+=transitionArea(i-1);
            if(i+1<soles.size()&&sole.depth>=soles.get(i+1).depth)transition+=transitionArea(i);
            result.add(new SoleQuantity(i,sole,length,slopeArea,transition));
        }
        return Collections.unmodifiableList(result);
    }
    /** Group gross excavation by exact stored depth, preserving ordered individual soles separately. */
    java.util.SortedMap<Double,Double> volumeByDepth(double length){
        java.util.SortedMap<Double,Double> result=new java.util.TreeMap<>();
        for(SoleQuantity q:quantities(length))result.merge(q.depth,q.totalVolume,Double::sum);
        return Collections.unmodifiableSortedMap(result);
    }
    /** Polygon in metres: x from left bottom edge, y positive downward. */
    List<double[]> outline(){
        List<double[]> points=new ArrayList<>();
        points.add(new double[]{-leftRun(),0});
        double x=0;
        for(int i=0;i<soles.size();i++){
            Sole s=soles.get(i);
            points.add(new double[]{x,s.depth});x+=s.width;points.add(new double[]{x,s.depth});
            if(i<transitionAngles.size())x+=transitionRun(i);
        }
        points.add(new double[]{x+rightRun(),0});
        return points;
    }
}
