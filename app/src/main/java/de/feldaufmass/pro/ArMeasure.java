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
    private final List<Point> helpers = new ArrayList<>();
    private final List<Point> objects = new ArrayList<>();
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
        target.add(targetIndex,source.remove(index));
        return true;
    }
    boolean removePoint(PointType type,int index) {
        List<Point> list=listFor(type);
        if(index<0||index>=list.size())return false;
        list.remove(index);return true;
    }
    boolean removeObject(int index) {
        if(index<0 || index>=objects.size()) return false;
        objects.remove(index); return true;
    }
    void addHelper(Point point, boolean tracking) {
        if (!tracking || interrupted) throw new IllegalStateException("AR-Tracking unterbrochen");
        if (point == null) throw new IllegalArgumentException("Punkt fehlt");
        helpers.add(point);
    }
    List<Point> helpers() { return Collections.unmodifiableList(new ArrayList<>(helpers)); }
    boolean removeHelper(int index) {
        if(index<0 || index>=helpers.size()) return false;
        helpers.remove(index); return true;
    }
    void clearHelpers() { helpers.clear(); }
    boolean hasObservations() { return !points.isEmpty() || !helpers.isEmpty() || !objects.isEmpty(); }
    void add(Point point, boolean tracking) {
        if (!tracking || interrupted) throw new IllegalStateException("AR-Tracking unterbrochen");
        if (point == null) throw new IllegalArgumentException("Punkt fehlt");
        points.add(point);
    }
    void trackingLost() { interrupted=true; }
    boolean isInterrupted() { return interrupted; }
    void reset() { points.clear(); helpers.clear(); objects.clear(); interrupted=false; }
    boolean undo() {
        if (points.isEmpty()) return false;
        points.remove(points.size()-1); return true;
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
