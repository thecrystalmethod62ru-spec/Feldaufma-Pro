package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local AR coordinates in metres, Y up. Measurements are provisional. */
final class ArMeasure {
    static final class Point {
        final double x, y, z;
        Point(double x, double y, double z) {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("Ungültiger AR-Punkt");
            this.x=x; this.y=y; this.z=z;
        }
        double horizontalTo(Point p) { return Math.hypot(p.x-x,p.z-z); }
        double spatialTo(Point p) { return Math.hypot(horizontalTo(p),p.y-y); }
        double elevationTo(Point p) { return p.y-y; }
    }
    private final List<Point> points = new ArrayList<>();
    private boolean interrupted;
    private double scale=1, controlMeasured=0, controlReference=0;
    double scale(){return scale;}
    double correctedHorizontalLength(){return horizontalLength()*scale;}
    void setControl(double measured,double reference){double next=controlScale(measured,reference);checkpoint();scale=next;controlMeasured=measured;controlReference=reference;}
    void clearControl(){if(controlMeasured>0){checkpoint();scale=1;controlMeasured=controlReference=0;}}
    private final List<Point> helpers = new ArrayList<>();
    private final List<Point> objects = new ArrayList<>();
    private final java.util.ArrayDeque<Snapshot> past=new java.util.ArrayDeque<>(), future=new java.util.ArrayDeque<>();
    private final java.util.IdentityHashMap<Point,String> names=new java.util.IdentityHashMap<>();
    String name(Point p,String fallback){String n=names.get(p);return n==null?fallback:n;}
    boolean rename(PointType type,int index,String name){
        List<Point> list=listFor(type);
        if(index<0||index>=list.size()||name==null||name.trim().isEmpty()||name.trim().length()>60)return false;
        checkpoint();names.put(list.get(index),name.trim());return true;
    }
    private final class Snapshot {
        final double savedScale=scale,savedMeasured=controlMeasured,savedReference=controlReference;
        final java.util.IdentityHashMap<Point,String> n=new java.util.IdentityHashMap<>(names);
        final List<Point> p=new ArrayList<>(points), h=new ArrayList<>(helpers), o=new ArrayList<>(objects);
        void restore(){scale=savedScale;controlMeasured=savedMeasured;controlReference=savedReference;points.clear();points.addAll(p);helpers.clear();helpers.addAll(h);objects.clear();objects.addAll(o);names.clear();names.putAll(n);}
    }
    private void checkpoint(){past.push(new Snapshot());if(past.size()>100)past.removeLast();future.clear();}
    boolean redo(){if(future.isEmpty())return false;past.push(new Snapshot());future.pop().restore();return true;}
    enum PointType { TRASSENPUNKT, HILFSPUNKT, OBJEKTPUNKT }
    private List<Point> listFor(PointType type) {
        switch(type) {
            case TRASSENPUNKT: return points;
            case HILFSPUNKT: return helpers;
            case OBJEKTPUNKT: return objects;
            default: throw new IllegalArgumentException("Unbekannter Punkttyp");
        }
    }
    List<Point> objects() { return Collections.unmodifiableList(new ArrayList<>(objects)); }
    boolean convertPoint(PointType from, int index, PointType to, int targetIndex) {
        if(from==null || to==null || from==to || interrupted) return false;
        List<Point> source=listFor(from), target=listFor(to);
        if(index<0 || index>=source.size() || targetIndex<0 || targetIndex>target.size()) return false;
        checkpoint(); target.add(targetIndex,source.remove(index));
        return true;
    }
    // A freshly captured helper already has an undo checkpoint. Classification
    // completes that same action instead of creating a second undo step.
    boolean resolveCapturedPoint(Point point,PointType type,int targetIndex){
        int index=helpers.indexOf(point);
        if(interrupted||index<0||type==PointType.HILFSPUNKT||type==null)return false;
        List<Point> target=listFor(type);
        if(targetIndex<0||targetIndex>target.size())return false;
        helpers.remove(index);target.add(targetIndex,point);return true;
    }
    boolean cancelCapturedPoint(Point point){
        if(helpers.isEmpty()||helpers.get(helpers.size()-1)!=point||past.isEmpty())return false;
        past.pop().restore();return true;
    }
    boolean removePoint(PointType type,int index) {
        List<Point> list=listFor(type);
        if(index<0||index>=list.size())return false;
        checkpoint(); list.remove(index);return true;
    }
    boolean removeObject(int index) {
        if(index<0 || index>=objects.size()) return false;
        checkpoint(); objects.remove(index); return true;
    }
    void addHelper(Point point, boolean tracking) {
        if (!tracking || interrupted) throw new IllegalStateException("AR-Tracking unterbrochen");
        if (point == null) throw new IllegalArgumentException("Punkt fehlt");
        checkpoint(); helpers.add(point);
    }
    List<Point> helpers() { return Collections.unmodifiableList(new ArrayList<>(helpers)); }
    boolean removeHelper(int index) {
        if(index<0 || index>=helpers.size()) return false;
        checkpoint(); helpers.remove(index); return true;
    }
    void clearHelpers() { if(!helpers.isEmpty()){checkpoint();helpers.clear();} }
    boolean hasObservations() { return !points.isEmpty() || !helpers.isEmpty() || !objects.isEmpty(); }
    void add(Point point, boolean tracking) {
        if (!tracking || interrupted) throw new IllegalStateException("AR-Tracking unterbrochen");
        if (point == null) throw new IllegalArgumentException("Punkt fehlt");
        checkpoint(); points.add(point);
    }
    void trackingLost() { interrupted=true; }
    boolean isInterrupted() { return interrupted; }
    void reset() { points.clear(); helpers.clear(); objects.clear(); past.clear(); future.clear(); names.clear(); scale=1;controlMeasured=controlReference=0; interrupted=false; }
    boolean undo() {
        if (past.isEmpty()) return false;
        future.push(new Snapshot()); past.pop().restore(); return true;
    }
    List<Point> points() { return Collections.unmodifiableList(new ArrayList<>(points)); }
    double horizontalLength() {
        double sum=0;
        for(int i=1;i<points.size();i++) sum+=points.get(i-1).horizontalTo(points.get(i));
        return sum;
    }
    double spatialLength() {
        double sum=0;
        for(int i=1;i<points.size();i++) sum+=points.get(i-1).spatialTo(points.get(i));
        return sum;
    }
    /** Horizontal scale only; never silently correct elevation or raw observations. */
    static double controlScale(double measured, double reference) {
        if (!Double.isFinite(measured) || !Double.isFinite(reference) || measured<=0 || reference<=0)
            throw new IllegalArgumentException("Ungültiges Kontrollmaß");
        double scale=reference/measured;
        if (!Double.isFinite(scale) || scale<=0) throw new IllegalArgumentException("Ungültiger Maßstab");
        return scale;
    }
}
