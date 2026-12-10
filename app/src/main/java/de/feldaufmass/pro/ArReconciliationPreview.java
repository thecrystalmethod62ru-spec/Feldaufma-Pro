package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.util.*;

/** Immutable pre-fallback point inventory. Comparison is read-only and uses
 * raw metric coordinates, not calibrated quantities or a rendered preview. */
final class ArReconciliationPreview {
    enum Kind { ORIGINAL, NEW, EDITED }
    private final Map<String,ArMeasure.Point> original;
    ArReconciliationPreview(Collection<ArMeasure.Point> points){
        Map<String,ArMeasure.Point> snapshot=new HashMap<>();
        for(ArMeasure.Point p:points){
            ArMeasure.Point old=snapshot.put(p.id,p);
            if(old!=null&&!same(old,p))throw new IllegalArgumentException("Mehrdeutige Punkt-ID");
        }
        original=Collections.unmodifiableMap(snapshot);
    }
    static ArReconciliationPreview from(ArMeasure measure){
        List<ArMeasure.Point> all=new ArrayList<>();
        measure.forEachSpatialPoint(all::add);
        return new ArReconciliationPreview(all);
    }
    private static boolean same(ArMeasure.Point a,ArMeasure.Point b){
        return a.x==b.x&&a.y==b.y&&a.z==b.z&&a.rawY==b.rawY&&a.heightFixed==b.heightFixed;
    }
    Kind kind(ArMeasure.Point p){
        ArMeasure.Point old=original.get(p.id);
        return old==null?Kind.NEW:same(old,p)?Kind.ORIGINAL:Kind.EDITED;
    }
    static final class Result {
        int unchanged,added,edited,removed,seams,ambiguousSeams;
        double maxNewShift,maxSeamLengthChange;
    }
    Result inspect(ArMeasure current,Pose provisionalToOriginal){
        List<ArMeasure.Point> all=new ArrayList<>();
        current.forEachSpatialPoint(all::add);
        List<List<ArMeasure.Point>> paths=new ArrayList<>();
        paths.add(current.points());
        for(ArMeasure.UtilityLine line:current.utilities())paths.add(line.vertices);
        List<ArMeasure.Point> area=new ArrayList<>(current.areaCorners);
        if(current.areaClosed&&area.size()>2)area.add(area.get(0));
        paths.add(area);
        return inspect(all,paths,provisionalToOriginal);
    }
    Result inspect(Collection<ArMeasure.Point> all,List<List<ArMeasure.Point>> paths,Pose provisionalToOriginal){
        Objects.requireNonNull(provisionalToOriginal);
        Result result=new Result();
        Map<String,ArMeasure.Point> seen=new HashMap<>();
        for(ArMeasure.Point p:all){
            ArMeasure.Point previous=seen.put(p.id,p);
            if(previous!=null){
                if(!same(previous,p))throw new IllegalArgumentException("Mehrdeutige Punkt-ID");
                continue;
            }
            switch(kind(p)){
                case ORIGINAL:result.unchanged++;break;
                case EDITED:result.edited++;break;
                case NEW:result.added++;result.maxNewShift=Math.max(result.maxNewShift,shift(p,provisionalToOriginal));break;
            }
        }
        for(String id:original.keySet())if(!seen.containsKey(id))result.removed++;
        for(List<ArMeasure.Point> path:paths)for(int i=1;i<path.size();i++){
            ArMeasure.Point a=path.get(i-1),b=path.get(i);
            Kind ka=kind(a),kb=kind(b);
            if(ka==Kind.EDITED||kb==Kind.EDITED){result.ambiguousSeams++;continue;}
            if(ka==kb)continue;
            double[] x=ka==Kind.NEW?mapped(a,provisionalToOriginal):xyz(a);
            double[] y=kb==Kind.NEW?mapped(b,provisionalToOriginal):xyz(b);
            double change=Math.abs(distance(x,y)-a.spatialTo(b));
            result.seams++;result.maxSeamLengthChange=Math.max(result.maxSeamLengthChange,change);
        }
        return result;
    }
    private static double[] xyz(ArMeasure.Point p){return new double[]{p.x,p.y,p.z};}
    private static double[] mapped(ArMeasure.Point p,Pose pose){
        float[] q=pose.getRotationQuaternion(),t=pose.getTranslation();
        double x=q[0],y=q[1],z=q[2],w=q[3],n=x*x+y*y+z*z+w*w;
        if(!Double.isFinite(n)||Math.abs(n-1)>.01)throw new IllegalArgumentException("Ungültige Referenzrotation");
        double k=2/n;
        double[] r={
            t[0]+(1-k*(y*y+z*z))*p.x+k*(x*y-z*w)*p.y+k*(x*z+y*w)*p.z,
            t[1]+k*(x*y+z*w)*p.x+(1-k*(x*x+z*z))*p.y+k*(y*z-x*w)*p.z,
            t[2]+k*(x*z-y*w)*p.x+k*(y*z+x*w)*p.y+(1-k*(x*x+y*y))*p.z};
        for(double v:r)if(!Double.isFinite(v))throw new IllegalArgumentException("Ungültige Referenzposition");
        return r;
    }
    private static double shift(ArMeasure.Point p,Pose pose){return distance(xyz(p),mapped(p,pose));}
    private static double distance(double[] a,double[] b){return Math.hypot(Math.hypot(a[0]-b[0],a[1]-b[1]),a[2]-b[2]);}
}
