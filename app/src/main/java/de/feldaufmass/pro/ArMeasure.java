package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local AR coordinates in metres, Y up. Measurements are provisional. */
final class ArMeasure {
    static final class Point {
        final double x, y, z;
        final String id;
        Point(double x, double y, double z) { this(x,y,z,java.util.UUID.randomUUID().toString()); }
        Point(double x,double y,double z,String id){
            if(id==null||id.isEmpty())throw new IllegalArgumentException("Punkt-ID fehlt");
            this.id=id;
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
    private final List<Point> references = new ArrayList<>();
    List<Point> references(){return Collections.unmodifiableList(new ArrayList<>(references));}
    boolean markReference(Point source){
        if(interrupted||source==null||(!points.contains(source)&&!helpers.contains(source)&&!objects.contains(source)))return false;
        if(references.stream().anyMatch(p->p.spatialTo(source)<0.001))return false;
        checkpoint();Point ref=new Point(source.x,source.y,source.z);references.add(ref);
        names.put(ref,name(source,"Referenz "+references.size()));return true;
    }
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
        final List<Point> p=new ArrayList<>(points), h=new ArrayList<>(helpers), o=new ArrayList<>(objects), r=new ArrayList<>(references);
        void restore(){scale=savedScale;controlMeasured=savedMeasured;controlReference=savedReference;points.clear();points.addAll(p);helpers.clear();helpers.addAll(h);objects.clear();objects.addAll(o);references.clear();references.addAll(r);names.clear();names.putAll(n);}
    }
    private void checkpoint(){past.push(new Snapshot());if(past.size()>100)past.removeLast();future.clear();}
    boolean redo(){if(future.isEmpty())return false;past.push(new Snapshot());future.pop().restore();return true;}
    enum PointType { TRASSENPUNKT, HILFSPUNKT, OBJEKTPUNKT, REFERENZPUNKT }
    private List<Point> listFor(PointType type) {
        switch(type) {
            case TRASSENPUNKT: return points;
            case HILFSPUNKT: return helpers;
            case OBJEKTPUNKT: return objects;
            case REFERENZPUNKT: return references;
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
    boolean hasObservations() { return !points.isEmpty() || !helpers.isEmpty() || !objects.isEmpty() || !references.isEmpty(); }
    void add(Point point, boolean tracking) {
        if (!tracking || interrupted) throw new IllegalStateException("AR-Tracking unterbrochen");
        if (point == null) throw new IllegalArgumentException("Punkt fehlt");
        checkpoint(); points.add(point);
    }
    void trackingLost() { interrupted=true; }
    boolean isInterrupted() { return interrupted; }
    /** Only the session controller may call this after validated registration. */
    void registrationConfirmed(){interrupted=false;past.clear();future.clear();}
    void reset() { points.clear(); helpers.clear(); objects.clear(); references.clear(); past.clear(); future.clear(); names.clear(); scale=1;controlMeasured=controlReference=0; interrupted=false; }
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
    /** Versioned draft containing raw coordinates and calibration, independent of ARCore session. */
    org.json.JSONObject draft() throws org.json.JSONException {
        org.json.JSONObject out=new org.json.JSONObject();
        out.put("version",1);out.put("scale",scale);out.put("controlMeasured",controlMeasured);out.put("controlReference",controlReference);
        for(PointType type:PointType.values()){
            org.json.JSONArray rows=new org.json.JSONArray();
            for(Point p:listFor(type)){
                org.json.JSONObject row=new org.json.JSONObject();
                row.put("id",p.id);row.put("x",p.x);row.put("y",p.y);row.put("z",p.z);
                if(names.containsKey(p))row.put("name",names.get(p));
                rows.put(row);
            }
            out.put(type.name(),rows);
        }
        return out;
    }
    /** Restore only into a disconnected state. New observations require registration. */
    void restoreDraft(org.json.JSONObject in) throws org.json.JSONException {
        if(in.getInt("version")!=1)throw new org.json.JSONException("Unbekannte AR-Entwurfsversion");
        double savedScale=in.getDouble("scale"), measured=in.getDouble("controlMeasured"), reference=in.getDouble("controlReference");
        if(!Double.isFinite(savedScale)||savedScale<=0||!Double.isFinite(measured)||!Double.isFinite(reference)
                ||measured<0||reference<0||(measured==0)!=(reference==0)
                ||(measured==0&&savedScale!=1)||(measured>0&&Math.abs(savedScale-controlScale(measured,reference))>1e-9))
            throw new org.json.JSONException("Ungültiges Kontrollmaß");
        ArMeasure parsed=new ArMeasure();
        for(PointType type:PointType.values()){
            org.json.JSONArray rows=type==PointType.REFERENZPUNKT?in.optJSONArray(type.name()):in.getJSONArray(type.name());
            if(rows==null)continue;
            for(int i=0;i<rows.length();i++){
                org.json.JSONObject row=rows.getJSONObject(i);
                Point p=new Point(row.getDouble("x"),row.getDouble("y"),row.getDouble("z"),row.optString("id",java.util.UUID.randomUUID().toString()));
                parsed.listFor(type).add(p);
                String name=row.optString("name","");
                if(!name.isEmpty())parsed.names.put(p,name);
            }
        }
        reset();points.addAll(parsed.points);helpers.addAll(parsed.helpers);objects.addAll(parsed.objects);references.addAll(parsed.references);names.putAll(parsed.names);
        scale=savedScale;controlMeasured=measured;controlReference=reference;
        interrupted=hasObservations();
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
