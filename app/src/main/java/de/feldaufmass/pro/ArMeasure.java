package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Local AR coordinates in metres, Y up. Measurements are provisional. */
final class ArMeasure {
    static final class Point {
        final double x, y, z, rawY;
        final boolean heightFixed;
        final String id;
        Point(double x, double y, double z) { this(x,y,z,java.util.UUID.randomUUID().toString()); }
        Point(double x,double y,double z,String id){this(x,y,z,id,y,false);}
        Point(double x,double y,double z,String id,double rawY,boolean heightFixed){
            if(id==null||id.isEmpty())throw new IllegalArgumentException("Punkt-ID fehlt");
            this.id=id;
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("Ungültiger AR-Punkt");
            if(!Double.isFinite(rawY))throw new IllegalArgumentException("Ungültige AR-Höhe");
            this.x=x; this.y=y; this.z=z; this.rawY=rawY; this.heightFixed=heightFixed;
        }
        double horizontalTo(Point p) { return Math.hypot(p.x-x,p.z-z); }
        double spatialTo(Point p) { return Math.hypot(horizontalTo(p),p.y-y); }
        double elevationTo(Point p) { return p.y-y; }
    }
    static final class UtilityLine {
        final String id,kind,catalogKey,name;
        final List<Point> vertices;
        UtilityLine(String id,String kind,String catalogKey,String name,List<Point> vertices){
            if(id==null||id.isEmpty()||(!"Rohr".equals(kind)&&!"Kabel".equals(kind))||catalogKey==null||catalogKey.trim().isEmpty()||name==null||name.trim().isEmpty())
                throw new IllegalArgumentException("Ungültige Leitung");
            this.id=id;this.kind=kind;this.catalogKey=catalogKey;this.name=name;
            this.vertices=Collections.unmodifiableList(new ArrayList<>(vertices));
        }
        Point atStation(double station,double scale){
            if(!Double.isFinite(station)||station<0||!Double.isFinite(scale)||scale<=0||vertices.size()<2)throw new IllegalArgumentException("Ungültige Station");
            double total=spatialLength(scale);
            if(station>total+1e-8)throw new IllegalArgumentException("Station außerhalb der Leitung");
            double remaining=Math.min(station,total);
            for(int i=1;i<vertices.size();i++){
                Point a=vertices.get(i-1),b=vertices.get(i);
                double length=Math.hypot(a.horizontalTo(b)*scale,a.elevationTo(b));
                if(length<=0)continue;
                if(remaining<=length+1e-8){double f=Math.min(1,remaining/length);return new Point(a.x+(b.x-a.x)*f,a.y+(b.y-a.y)*f,a.z+(b.z-a.z)*f);}
                remaining-=length;
            }
            throw new IllegalArgumentException("Station nicht bestimmbar");
        }
        /** Axis estimate from explicitly confirmed crown observations only.
         * Diameter is in metres; raw observations remain unchanged.
         * Not suitable for side observations or steep/vertical pipes.
         */
        List<Point> estimatedAxisFromCrown(double outerDiameterMetres){
            if(!Double.isFinite(outerDiameterMetres)||outerDiameterMetres<=0)
                throw new IllegalArgumentException("Ungültiger Außendurchmesser");
            if(vertices.size()<2)throw new IllegalStateException("Leitung unvollständig");
            if(!"Rohr".equals(kind))throw new IllegalStateException("Rohrachse nur für Rohre");
            // Restrict the vertical crown offset approximation to near-horizontal runs.
            for(int i=1;i<vertices.size();i++){
                Point a=vertices.get(i-1),b=vertices.get(i);
                double horizontal=a.horizontalTo(b);
                if(horizontal<0.001||Math.abs(a.elevationTo(b))>horizontal*0.1)
                    throw new IllegalStateException("Rohrachse bei steiler oder senkrechter Leitung nicht bestimmbar");
            }
            List<Point> axis=new ArrayList<>();
            for(Point p:vertices)axis.add(new Point(p.x,p.y-outerDiameterMetres/2,p.z,p.id));
            return Collections.unmodifiableList(axis);
        }
        double horizontalLength(double scale){
            double sum=0;for(int i=1;i<vertices.size();i++)sum+=vertices.get(i-1).horizontalTo(vertices.get(i))*scale;return sum;
        }
        double spatialLength(double scale){
            double sum=0;for(int i=1;i<vertices.size();i++){Point a=vertices.get(i-1),b=vertices.get(i);sum+=Math.hypot(a.horizontalTo(b)*scale,a.elevationTo(b));}return sum;
        }
    }
    enum LocationQuality { GEMESSEN, ABGELEITET, VERMUTET }
    static final class UtilityFitting {
        final String id,lineId,catalogKey,label,source;
        final LocationQuality quality;
        final Point position;
        UtilityFitting(String id,String lineId,String catalogKey,String label,LocationQuality quality,Point position,String source){
            if(id==null||id.isEmpty()||lineId==null||lineId.isEmpty()||catalogKey==null||catalogKey.isEmpty()||label==null||label.trim().isEmpty()||quality==null||position==null||source==null||source.trim().isEmpty())throw new IllegalArgumentException("Ungültige Verbindung");
            this.id=id;this.lineId=lineId;this.catalogKey=catalogKey;this.label=label;this.quality=quality;this.position=position;this.source=source;
        }
    }
    private final List<UtilityFitting> fittings=new ArrayList<>();
    List<UtilityFitting> fittings(){return Collections.unmodifiableList(new ArrayList<>(fittings));}
    String addFitting(String lineId,String catalogKey,String label,LocationQuality quality,Point position,String source){
        if(interrupted||utilities.stream().noneMatch(l->l.id.equals(lineId)))throw new IllegalStateException("Leitung oder AR-Bezug fehlt");
        UtilityFitting fitting=new UtilityFitting(java.util.UUID.randomUUID().toString(),lineId,catalogKey,label,quality,new Point(position.x,position.y,position.z),source);
        checkpoint();fittings.add(fitting);return fitting.id;
    }
    boolean removeFitting(String id){
        if(interrupted)return false;
        for(int i=0;i<fittings.size();i++)if(fittings.get(i).id.equals(id)){checkpoint();fittings.remove(i);return true;}
        return false;
    }
    private final List<UtilityLine> utilities=new ArrayList<>();
    List<UtilityLine> utilities(){return Collections.unmodifiableList(new ArrayList<>(utilities));}
    String createUtility(String kind,String catalogKey,String name){
        if(interrupted)throw new IllegalStateException("AR-Tracking unterbrochen");
        UtilityLine line=new UtilityLine(java.util.UUID.randomUUID().toString(),kind,catalogKey,name,Collections.emptyList());
        checkpoint();utilities.add(line);return line.id;
    }
    /** Metadata-only correction; keep all raw observations and stable IDs.
     * Linked profile entries and fittings require a coordinated edit. */
    boolean correctPipeCatalog(UtilityLine expected,PipeCatalog.Entry replacement){
        if(interrupted||expected==null||replacement==null||!"Rohr".equals(expected.kind))return false;
        PipeCatalog.Entry allowed=ArAiDiameterCommand.replacement(expected.catalogKey,replacement.diameter);
        if(allowed==null||!allowed.key().equals(replacement.key())||expected.catalogKey.equals(allowed.key()))return false;
        int index=utilities.indexOf(expected);if(index<0)return false;
        for(UtilityFitting fitting:fittings)if(fitting.lineId.equals(expected.id))return false;
        try{
            for(String raw:segmentProfiles.values()){
                org.json.JSONObject profile=new org.json.JSONObject(raw);
                org.json.JSONArray items=profile.optJSONArray("utilities");
                if(profile.has("utilities")&&items==null)return false;
                if(items==null)continue;
                for(int i=0;i<items.length();i++)if(expected.id.equals(items.getJSONObject(i).optString("utilityId","")))return false;
            }
        }catch(org.json.JSONException e){return false;}
        checkpoint();
        utilities.set(index,new UtilityLine(expected.id,expected.kind,allowed.key(),allowed.label(),expected.vertices));
        return true;
    }
    boolean appendUtilityPath(String id,List<Point> additions){
        if(interrupted||additions==null||additions.isEmpty())return false;
        for(int i=0;i<utilities.size();i++){
            UtilityLine line=utilities.get(i);if(!line.id.equals(id))continue;
            List<Point> next=new ArrayList<>(line.vertices);
            for(Point p:additions){
                if(p==null)return false;
                if(next.isEmpty()||next.get(next.size()-1).spatialTo(p)>=0.001)
                    next.add(new Point(p.x,p.y,p.z));
            }
            if(next.size()==line.vertices.size())return false;
            checkpoint();utilities.set(i,new UtilityLine(line.id,line.kind,line.catalogKey,line.name,next));return true;
        }
        return false;
    }
    boolean appendUtilityPoint(String id,Point point){
        if(interrupted||point==null)return false;
        for(int i=0;i<utilities.size();i++){
            UtilityLine line=utilities.get(i);if(!line.id.equals(id))continue;
            List<Point> next=new ArrayList<>(line.vertices);
            if(!next.isEmpty()&&next.get(next.size()-1).spatialTo(point)<0.001)return false;
            next.add(new Point(point.x,point.y,point.z));
            checkpoint();utilities.set(i,new UtilityLine(line.id,line.kind,line.catalogKey,line.name,next));return true;
        }
        return false;
    }
    /** Replace a measured utility path without changing its identity or catalog assignment. */
    /** Translate a complete utility relative to the selected trench segment.
     * Positive lateral metres point to the right of the route; positive depth is down.
     */
    boolean offsetUtility(String id,int segment,String startId,String endId,double lateral,double depth){
        if(interrupted||segment<0||segment>=points.size()-1||!Double.isFinite(lateral)||!Double.isFinite(depth)||!Double.isFinite(scale)||scale<=0)return false;
        Point a=points.get(segment),b=points.get(segment+1);
        if(!a.id.equals(startId)||!b.id.equals(endId))return false;
        double dx=b.x-a.x,dz=b.z-a.z,length=Math.hypot(dx,dz);
        if(length<0.001||Math.hypot(lateral,depth)<0.000001)return false;
        for(UtilityLine line:utilities){
            if(!line.id.equals(id))continue;
            List<Point> replacement=new ArrayList<>();
            for(Point p:line.vertices){
                double x=p.x-dz/length*lateral/scale,y=p.y-depth,z=p.z+dx/length*lateral/scale;
                if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))return false;
                replacement.add(new Point(x,y,z,p.id,p.rawY,p.heightFixed));
            }
            return updateUtilityPath(id,replacement);
        }
        return false;
    }
    boolean updateUtilityPath(String id,List<Point> replacement){
        if(interrupted||replacement==null||replacement.size()<2)return false;
        for(int i=0;i<utilities.size();i++){
            UtilityLine line=utilities.get(i);
            if(!line.id.equals(id))continue;
            if(replacement.size()!=line.vertices.size())return false;
            List<Point> next=new ArrayList<>();
            for(int k=0;k<replacement.size();k++){
                Point p=replacement.get(k),original=line.vertices.get(k);
                if(p==null||!original.id.equals(p.id))return false;
                if(k>0&&next.get(k-1).spatialTo(p)<0.001)return false;
                next.add(p);
            }
            // Fittings need their own coordinated relocation; do not silently detach them.
            for(UtilityFitting fitting:fittings)if(fitting.lineId.equals(id))return false;
            UtilityLine updated=new UtilityLine(line.id,line.kind,line.catalogKey,line.name,next);
            checkpoint();utilities.set(i,updated);return true;
        }
        return false;
    }
    boolean removeUtility(String id){
        if(interrupted)return false;
        for(int i=0;i<utilities.size();i++)if(utilities.get(i).id.equals(id)){checkpoint();utilities.remove(i);fittings.removeIf(f->f.lineId.equals(id));return true;}
        return false;
    }
    private final List<Point> points = new ArrayList<>();
    final List<Point> areaCorners = new ArrayList<>();
    volatile boolean areaClosed;
    private boolean interrupted;
    private boolean heightFixEnabled;
    boolean heightFixEnabled(){return heightFixEnabled;}
    void setHeightFixEnabled(boolean enabled){heightFixEnabled=enabled;}
    private boolean captureAtSole;
    void setCaptureAtSole(boolean enabled){captureAtSole=enabled;}
    private Point normalizeRouteHeight(Point p){
        if(!captureAtSole)return p;
        return new Point(p.x,p.y+nextRouteDepth,p.z,p.id,p.rawY,false);
    }
    private Point routeHeight(Point p){return heightFixEnabled&&!points.isEmpty()?new Point(p.x,points.get(points.size()-1).y,p.z,p.id,p.rawY,true):p;}
    private double scale=1, controlMeasured=0, controlReference=0;
    double nextRouteWidth=Double.NaN;
    double nextRouteDepth=0;
    final ArConstructionState constructionState=new ArConstructionState();
    void setConstructionState(double from,double to,ArConstructionState.State state,double height){
        if(interrupted)throw new IllegalArgumentException("Registrierung erforderlich");
        double total=0;for(int i=1;i<points.size();i++)total+=points.get(i-1).horizontalTo(points.get(i))*scale;
        ArConstructionState candidate=new ArConstructionState();
        for(ArConstructionState.Range range:constructionState.snapshot())candidate.set(range.from,range.to,range.state,range.fillHeight,Math.max(total,range.to));
        candidate.set(from,to,state,height,total);
        checkpoint();constructionState.clear();
        for(ArConstructionState.Range range:candidate.snapshot())constructionState.set(range.from,range.to,range.state,range.fillHeight,Math.max(total,range.to));
    }
    final java.util.ArrayList<Double> routeDepths=new java.util.ArrayList<>();
    final java.util.ArrayList<Double> routeWidths=new java.util.ArrayList<>();
    private final java.util.HashMap<String,double[]> segmentCuts=new java.util.HashMap<>();
    private final java.util.HashMap<String,String> segmentSurfaces=new java.util.HashMap<>();
    private final java.util.HashMap<String,String> segmentProfiles=new java.util.HashMap<>();
    String segmentProfile(int index){return segmentProfiles.get(cutKey(index));}
    void setSegmentProfile(int index,org.json.JSONObject profile) throws org.json.JSONException{
        if(interrupted||index<0||index+1>=points.size()||profile==null)throw new IllegalArgumentException("Ungültiger Profilabschnitt");
        double w=profile.getDouble("width"),h=profile.getDouble("depth");
        if(!Double.isFinite(w)||!Double.isFinite(h)||w<=0||h<=0||w>100||h>100)throw new IllegalArgumentException("Ungültige Profilmaße");
        String encoded=profile.toString();
        checkpoint();segmentProfiles.put(cutKey(index),encoded);
    }

    void applyProjectSection(int index,org.json.JSONObject profile,String surface,double left,double right)throws org.json.JSONException{
        if(interrupted||index<0||index+1>=points.size()||index>=routeWidths.size()||index>=routeDepths.size())throw new IllegalArgumentException("Ungültiger Abschnitt");
        double w=profile.getDouble("width"),h=profile.getDouble("depth");
        if(!Double.isFinite(w)||!Double.isFinite(h)||w<=0||h<=0||w>100||h>100||!Double.isFinite(left)||!Double.isFinite(right)||left<0||right<0||left>100||right>100||!java.util.Arrays.asList("Asphalt","Pflaster","Rasen","Unbekannt").contains(surface))throw new IllegalArgumentException("Ungültiges Abschnittsprofil");
        String key=cutKey(index),encoded=profile.toString();
        checkpoint();
        segmentProfiles.put(key,encoded);segmentSurfaces.put(key,surface);segmentCuts.put(key,new double[]{left,right});
        routeWidths.set(index,w);routeDepths.set(index,h);
    }
    String segmentSurface(int index,String fallback){return segmentSurfaces.getOrDefault(cutKey(index),fallback);}
    void setSegmentSurface(int index,String surface,double left,double right){
        if(!java.util.Arrays.asList("Asphalt","Pflaster","Rasen","Unbekannt").contains(surface))throw new IllegalArgumentException("Ungültiger Belag");
        setSegmentCut(index,left,right);
        segmentSurfaces.put(cutKey(index),surface);
    }

    private String cutKey(int index){return points.get(index).id+":"+points.get(index+1).id;}
    double[] segmentCut(int index,double left,double right){
        double[] value=segmentCuts.get(cutKey(index));return value==null?new double[]{left,right}:value.clone();
    }
    void setSegmentCut(int index,double left,double right){
        if(interrupted||index<0||index+1>=points.size()||!Double.isFinite(left)||!Double.isFinite(right)||left<0||right<0||left>100||right>100)throw new IllegalArgumentException("Ungültiger Nachschnitt");
        checkpoint();segmentCuts.put(cutKey(index),new double[]{left,right});
    }

    double scale(){return scale;}
    double correctedHorizontalLength(){return horizontalLength()*scale;}
    void setControl(double measured,double reference){double next=controlScale(measured,reference);checkpoint();scale=next;controlMeasured=measured;controlReference=reference;}
    void clearControl(){if(controlMeasured>0){checkpoint();scale=1;controlMeasured=controlReference=0;}}
    private final List<Point> helpers = new ArrayList<>();
    private final List<Point> objects = new ArrayList<>();
    private final List<Point> references = new ArrayList<>();
    private final java.util.HashMap<String,Integer> referenceMarkers=new java.util.HashMap<>();
    Integer referenceMarker(Point p){return p==null||!references.contains(p)?null:referenceMarkers.get(p.id);}
    boolean assignReferenceMarker(Point p,Integer marker){
        if(interrupted||p==null||!references.contains(p)||marker!=null&&(marker<0||marker>586))return false;
        if(marker!=null)for(Point other:references)if(other!=p&&marker.equals(referenceMarkers.get(other.id)))return false;
        if(java.util.Objects.equals(referenceMarkers.get(p.id),marker))return true;
        checkpoint();if(marker==null)referenceMarkers.remove(p.id);else referenceMarkers.put(p.id,marker);return true;
    }
    List<Point> references(){return Collections.unmodifiableList(new ArrayList<>(references));}
    boolean markReference(Point source){
        if(interrupted||source==null||(!points.contains(source)&&!helpers.contains(source)&&!objects.contains(source)))return false;
        if(references.stream().anyMatch(p->p.spatialTo(source)<0.001))return false;
        checkpoint();Point ref=new Point(source.x,source.y,source.z);references.add(ref);
        names.put(ref,name(source,"Referenz "+references.size()));return true;
    }
    private final java.util.ArrayDeque<Snapshot> past=new java.util.ArrayDeque<>(), future=new java.util.ArrayDeque<>();
    static final class ObjectDimensions {
        final double length,width,depth,rotation;
        final boolean round;
        ObjectDimensions(double length,double width,double depth,double rotation){this(length,width,depth,rotation,false);}
        ObjectDimensions(double length,double width,double depth,double rotation,boolean round){
            if(!Double.isFinite(length)||!Double.isFinite(width)||!Double.isFinite(depth)||!Double.isFinite(rotation)||length<=0||width<=0||depth<0)throw new IllegalArgumentException("Ungültige Objektmaße");
            this.round=round;this.length=length;this.width=round?length:width;this.depth=depth;this.rotation=round?0:rotation;
        }
    }
    private final java.util.HashMap<String,ObjectDimensions> objectDimensions=new java.util.HashMap<>();
    ObjectDimensions objectDimensions(Point p){return objectDimensions.get(p.id);}
    boolean setObjectDimensions(Point p,ObjectDimensions dimensions){
        if(!objects.contains(p)||dimensions==null)return false;
        return setObjectGeometry(p,dimensions,null);
    }
    boolean setObjectGeometry(Point p,ObjectDimensions dimensions,Point center){
        int index=objects.indexOf(p);if(index<0||dimensions==null)return false;
        checkpoint();
        if(center!=null){Point replacement=new Point(center.x,center.y,center.z,p.id);objects.set(index,replacement);String name=names.remove(p);if(name!=null)names.put(replacement,name);}
        objectDimensions.put(p.id,dimensions);return true;
    }
    private final java.util.IdentityHashMap<Point,String> names=new java.util.IdentityHashMap<>();
    String name(Point p,String fallback){String n=names.get(p);return n==null?fallback:n;}
    boolean rename(PointType type,int index,String name){
        List<Point> list=listFor(type);
        if(index<0||index>=list.size()||name==null||name.trim().isEmpty()||name.trim().length()>60)return false;
        checkpoint();names.put(list.get(index),name.trim());return true;
    }
    private final class Snapshot {
        final java.util.ArrayList<Double> savedWidths=new java.util.ArrayList<>(routeWidths),savedDepths=new java.util.ArrayList<>(routeDepths);
        final double savedNextWidth=nextRouteWidth,savedNextDepth=nextRouteDepth;
        final java.util.HashMap<String,String> savedProfiles=new java.util.HashMap<>(segmentProfiles);
        final java.util.HashMap<String,String> savedSurfaces=new java.util.HashMap<>(segmentSurfaces);
        final java.util.HashMap<String,double[]> savedCuts=new java.util.HashMap<>(segmentCuts);
        final java.util.List<ArConstructionState.Range> savedConstruction=constructionState.snapshot();
        final double savedScale=scale,savedMeasured=controlMeasured,savedReference=controlReference;
        final java.util.HashMap<String,ObjectDimensions> dimensions=new java.util.HashMap<>(objectDimensions);
        final java.util.HashMap<String,Integer> markers=new java.util.HashMap<>(referenceMarkers);
        final java.util.IdentityHashMap<Point,String> n=new java.util.IdentityHashMap<>(names);
        final List<Point> p=new ArrayList<>(points), h=new ArrayList<>(helpers), o=new ArrayList<>(objects), r=new ArrayList<>(references);
        final List<UtilityLine> u=new ArrayList<>(utilities);
        final List<UtilityFitting> f=new ArrayList<>(fittings);
        void restore(){routeWidths.clear();routeWidths.addAll(savedWidths);routeDepths.clear();routeDepths.addAll(savedDepths);nextRouteWidth=savedNextWidth;nextRouteDepth=savedNextDepth;referenceMarkers.clear();referenceMarkers.putAll(markers);segmentProfiles.clear();segmentProfiles.putAll(savedProfiles);segmentSurfaces.clear();segmentSurfaces.putAll(savedSurfaces);segmentCuts.clear();segmentCuts.putAll(savedCuts);constructionState.clear();for(ArConstructionState.Range range:savedConstruction)constructionState.set(range.from,range.to,range.state,range.fillHeight,range.to);scale=savedScale;controlMeasured=savedMeasured;controlReference=savedReference;points.clear();points.addAll(p);helpers.clear();helpers.addAll(h);objects.clear();objects.addAll(o);references.clear();references.addAll(r);utilities.clear();utilities.addAll(u);fittings.clear();fittings.addAll(f);names.clear();names.putAll(n);objectDimensions.clear();objectDimensions.putAll(dimensions);}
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
    private void pruneObsoleteSections(){
        java.util.HashSet<String> active=new java.util.HashSet<>();
        for(int i=0;i+1<points.size();i++)active.add(cutKey(i));
        segmentProfiles.keySet().retainAll(active);
        segmentSurfaces.keySet().retainAll(active);
        segmentCuts.keySet().retainAll(active);
    }
    private void inheritMergedSection(String original,int index){
        if(original==null)return;
        String key=cutKey(index-1);
        String profile=segmentProfiles.get(original),surface=segmentSurfaces.get(original);
        double[] cut=segmentCuts.get(original);
        if(profile!=null)segmentProfiles.put(key,profile);else segmentProfiles.remove(key);
        if(surface!=null)segmentSurfaces.put(key,surface);else segmentSurfaces.remove(key);
        if(cut!=null)segmentCuts.put(key,cut.clone());else segmentCuts.remove(key);
    }
    private void inheritSplitSection(String original,int insertion){
        if(original==null)return;
        String profile=segmentProfiles.get(original),surface=segmentSurfaces.get(original);
        double[] cut=segmentCuts.get(original);
        for(int i=insertion-1;i<=insertion;i++){
            String key=cutKey(i);
            if(profile!=null)segmentProfiles.put(key,profile);
            if(surface!=null)segmentSurfaces.put(key,surface);
            if(cut!=null)segmentCuts.put(key,cut.clone());
        }
    }
    boolean convertPoint(PointType from, int index, PointType to, int targetIndex) {
        if(from==null || to==null || from==to || interrupted) return false;
        List<Point> source=listFor(from), target=listFor(to);
        if(index<0 || index>=source.size() || targetIndex<0 || targetIndex>target.size()) return false;
        String split=to==PointType.TRASSENPUNKT&&targetIndex>0&&targetIndex<points.size()?cutKey(targetIndex-1):null;
        String merge=from==PointType.TRASSENPUNKT&&index>0&&index+1<points.size()?cutKey(index-1):null;
        checkpoint(); Point moved=source.remove(index);if(from==PointType.REFERENZPUNKT)referenceMarkers.remove(moved.id);target.add(targetIndex,moved);
        inheritMergedSection(merge,index);
        inheritSplitSection(split,targetIndex);
        pruneObsoleteSections();
        return true;
    }
    // A freshly captured helper already has an undo checkpoint. Classification
    // completes that same action instead of creating a second undo step.
    boolean resolveCapturedPoint(Point point,PointType type,int targetIndex){
        int index=helpers.indexOf(point);
        if(interrupted||index<0||type==PointType.HILFSPUNKT||type==null)return false;
        List<Point> target=listFor(type);
        if(targetIndex<0||targetIndex>target.size())return false;
        String split=type==PointType.TRASSENPUNKT&&targetIndex>0&&targetIndex<points.size()?cutKey(targetIndex-1):null;
        helpers.remove(index);Point resolved=type==PointType.TRASSENPUNKT?(targetIndex==points.size()?routeHeight(normalizeRouteHeight(point)):normalizeRouteHeight(point)):point;target.add(targetIndex,resolved);inheritSplitSection(split,targetIndex);pruneObsoleteSections();String label=names.remove(point);if(label!=null)names.put(resolved,label);return true;
    }
    boolean resolveNamedObject(Point point,String label){
        if(label==null||label.trim().isEmpty()||label.length()>60)return false;
        if(!resolveCapturedPoint(point,PointType.OBJEKTPUNKT,objects.size()))return false;
        names.put(point,label);
        return true;
    }
    boolean cancelCapturedPoint(Point point){
        if(helpers.isEmpty()||helpers.get(helpers.size()-1)!=point||past.isEmpty())return false;
        past.pop().restore();return true;
    }
    boolean removePoint(PointType type,int index) {
        List<Point> list=listFor(type);
        if(index<0||index>=list.size())return false;
        String merge=type==PointType.TRASSENPUNKT&&index>0&&index+1<points.size()?cutKey(index-1):null;
        checkpoint(); Point removed=list.remove(index);if(type==PointType.REFERENZPUNKT)referenceMarkers.remove(removed.id);
        inheritMergedSection(merge,index);pruneObsoleteSections();return true;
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
    // Empty utility definitions are draft data, not measured spatial coordinates.
    boolean hasSpatialObservations(){
        if(!areaCorners.isEmpty()||!points.isEmpty()||!helpers.isEmpty()||!objects.isEmpty()||!references.isEmpty()||!fittings.isEmpty())return true;
        for(UtilityLine line:utilities)if(!line.vertices.isEmpty())return true;
        return false;
    }
    boolean hasObservations() { return hasSpatialObservations() || !utilities.isEmpty(); }
    void add(Point point, boolean tracking) {
        if (!tracking || interrupted) throw new IllegalStateException("AR-Tracking unterbrochen");
        if (point == null) throw new IllegalArgumentException("Punkt fehlt");
        checkpoint(); points.add(routeHeight(normalizeRouteHeight(point)));
    }
    void trackingLost() { interrupted=true; }
    boolean isInterrupted() { return interrupted; }
    /** Only the session controller may call this after validated registration. */
    void registrationConfirmed(){interrupted=false;past.clear();future.clear();}
    /** Validated workspace replacement with unchanged live project geometry. */
    void registrationReconfirmed(){interrupted=false;}
    void reset() { areaCorners.clear();areaClosed=false;referenceMarkers.clear();segmentProfiles.clear();segmentSurfaces.clear();segmentCuts.clear();constructionState.clear();heightFixEnabled=false;objectDimensions.clear();nextRouteWidth=Double.NaN;routeWidths.clear();nextRouteDepth=0;routeDepths.clear();points.clear(); helpers.clear(); objects.clear(); references.clear(); utilities.clear(); fittings.clear(); past.clear(); future.clear(); names.clear(); scale=1;controlMeasured=controlReference=0; interrupted=false; }
    boolean undo() {
        if (past.isEmpty()) return false;
        future.push(new Snapshot()); past.pop().restore(); return true;
    }
    // Render-thread traversal without allocating copies of long route lists.
    void forEachSpatialPoint(java.util.function.Consumer<Point> action){
        points.forEach(action);helpers.forEach(action);objects.forEach(action);
        references.forEach(action);areaCorners.forEach(action);
        for(UtilityLine line:utilities)line.vertices.forEach(action);
        for(UtilityFitting fitting:fittings)action.accept(fitting.position);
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
        out.put("nextRouteDepth",nextRouteDepth);org.json.JSONArray depths=new org.json.JSONArray();for(double d:routeDepths)depths.put(d);out.put("routeDepths",depths);
        if(Double.isFinite(nextRouteWidth))out.put("nextRouteWidth",nextRouteWidth);
        org.json.JSONArray widths=new org.json.JSONArray();for(double w:routeWidths)widths.put(w);out.put("routeWidths",widths);
        org.json.JSONArray states=new org.json.JSONArray();
        for(ArConstructionState.Range range:constructionState.snapshot())states.put(new org.json.JSONObject().put("from",range.from).put("to",range.to).put("state",range.state.name()).put("fillHeight",range.fillHeight));
        out.put("constructionStates",states);
        org.json.JSONObject cuts=new org.json.JSONObject();for(java.util.Map.Entry<String,double[]> e:segmentCuts.entrySet())cuts.put(e.getKey(),new org.json.JSONArray().put(e.getValue()[0]).put(e.getValue()[1]));out.put("segmentCuts",cuts);
        out.put("segmentSurfaces",new org.json.JSONObject(segmentSurfaces));
        out.put("segmentProfiles",new org.json.JSONObject(segmentProfiles));
        out.put("version",1);out.put("scale",scale);out.put("controlMeasured",controlMeasured);out.put("controlReference",controlReference);
        for(PointType type:PointType.values()){
            org.json.JSONArray rows=new org.json.JSONArray();
            for(Point p:listFor(type)){
                org.json.JSONObject row=new org.json.JSONObject();
                row.put("id",p.id);row.put("x",p.x);row.put("y",p.y);row.put("z",p.z);row.put("rawY",p.rawY);row.put("heightFixed",p.heightFixed);
                if(names.containsKey(p))row.put("name",names.get(p));
                if(type==PointType.REFERENZPUNKT&&referenceMarkers.containsKey(p.id))row.put("aprilTag36h11",referenceMarkers.get(p.id));
                ObjectDimensions dim=objects.contains(p)?objectDimensions.get(p.id):null;
                if(dim!=null)row.put("dimensions",new org.json.JSONObject().put("length",dim.length).put("width",dim.width).put("depth",dim.depth).put("rotation",dim.rotation).put("round",dim.round));
                rows.put(row);
            }
            out.put(type.name(),rows);
        }
        org.json.JSONArray lines=new org.json.JSONArray();
        for(UtilityLine line:utilities){
            org.json.JSONObject row=new org.json.JSONObject().put("id",line.id).put("kind",line.kind).put("catalogKey",line.catalogKey).put("name",line.name);
            org.json.JSONArray vertices=new org.json.JSONArray();
            for(Point p:line.vertices)vertices.put(new org.json.JSONObject().put("id",p.id).put("x",p.x).put("y",p.y).put("z",p.z));
            row.put("vertices",vertices);lines.put(row);
        }
        out.put("utilities",lines);
        if(!areaCorners.isEmpty()){
            org.json.JSONArray corners=new org.json.JSONArray();
            for(Point p:areaCorners)corners.put(new org.json.JSONObject().put("id",p.id).put("x",p.x).put("y",p.y).put("z",p.z));
            out.put("areaCorners",corners).put("areaClosed",areaClosed);
        }
        org.json.JSONArray parts=new org.json.JSONArray();
        for(UtilityFitting f:fittings)parts.put(new org.json.JSONObject().put("id",f.id).put("lineId",f.lineId).put("catalogKey",f.catalogKey).put("label",f.label).put("quality",f.quality.name()).put("source",f.source).put("pointId",f.position.id).put("x",f.position.x).put("y",f.position.y).put("z",f.position.z));
        out.put("utilityFittings",parts);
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
        org.json.JSONArray corners=in.optJSONArray("areaCorners");
        if(corners!=null){
            java.util.Set<String> ids=new java.util.HashSet<>();
            for(int i=0;i<corners.length();i++){
                org.json.JSONObject p=corners.getJSONObject(i);
                String id=p.getString("id");if(!ids.add(id))throw new org.json.JSONException("Doppelte Flächenpunkt-ID");
                parsed.areaCorners.add(new Point(p.getDouble("x"),p.getDouble("y"),p.getDouble("z"),id));
            }
            parsed.areaClosed=in.optBoolean("areaClosed",false);
            if(parsed.areaClosed)try{ArArea.compute(parsed.areaCorners,savedScale);}catch(IllegalArgumentException ex){throw new org.json.JSONException("Ungültige geschlossene Fläche");}
        }
        for(PointType type:PointType.values()){
            org.json.JSONArray rows=type==PointType.REFERENZPUNKT?in.optJSONArray(type.name()):in.getJSONArray(type.name());
            if(rows==null)continue;
            for(int i=0;i<rows.length();i++){
                org.json.JSONObject row=rows.getJSONObject(i);
                Point p=new Point(row.getDouble("x"),row.getDouble("y"),row.getDouble("z"),row.optString("id",java.util.UUID.randomUUID().toString()),row.optDouble("rawY",row.getDouble("y")),row.optBoolean("heightFixed",false));
                parsed.listFor(type).add(p);
                if(type==PointType.REFERENZPUNKT&&row.has("aprilTag36h11")){
                    int marker=row.getInt("aprilTag36h11");if(marker<0||marker>586||parsed.referenceMarkers.containsValue(marker))throw new org.json.JSONException("Ungültige oder doppelte AprilTag-ID");
                    parsed.referenceMarkers.put(p.id,marker);
                }
                String name=row.optString("name","");
                if(!name.isEmpty())parsed.names.put(p,name);
                org.json.JSONObject dim=row.optJSONObject("dimensions");
                if(dim!=null)parsed.objectDimensions.put(p.id,new ObjectDimensions(dim.getDouble("length"),dim.getDouble("width"),dim.getDouble("depth"),dim.getDouble("rotation"),dim.optBoolean("round",false)));
            }
        }
        org.json.JSONArray lines=in.optJSONArray("utilities");
        if(lines!=null){
            java.util.HashSet<String> ids=new java.util.HashSet<>();
            for(int i=0;i<lines.length();i++){
                org.json.JSONObject row=lines.getJSONObject(i);
                String id=row.getString("id");if(!ids.add(id))throw new org.json.JSONException("Doppelte Leitungs-ID");
                List<Point> vertices=new ArrayList<>();
                org.json.JSONArray v=row.getJSONArray("vertices");
                for(int j=0;j<v.length();j++){org.json.JSONObject p=v.getJSONObject(j);vertices.add(new Point(p.getDouble("x"),p.getDouble("y"),p.getDouble("z"),p.getString("id")));}
                parsed.utilities.add(new UtilityLine(id,row.getString("kind"),row.getString("catalogKey"),row.getString("name"),vertices));
            }
        }
        org.json.JSONArray parts=in.optJSONArray("utilityFittings");
        if(parts!=null){
            java.util.HashSet<String> ids=new java.util.HashSet<>();
            for(int i=0;i<parts.length();i++){
                org.json.JSONObject row=parts.getJSONObject(i);
                String id=row.getString("id"),lineId=row.getString("lineId");
                if(!ids.add(id)||parsed.utilities.stream().noneMatch(l->l.id.equals(lineId)))throw new org.json.JSONException("Ungültige Verbindungs-ID");
                parsed.fittings.add(new UtilityFitting(id,lineId,row.getString("catalogKey"),row.getString("label"),LocationQuality.valueOf(row.getString("quality")),new Point(row.getDouble("x"),row.getDouble("y"),row.getDouble("z"),row.getString("pointId")),row.getString("source")));
            }
        }
        org.json.JSONArray states=in.optJSONArray("constructionStates");
        if(states!=null)for(int i=0;i<states.length();i++){
            org.json.JSONObject row=states.getJSONObject(i);
            try{parsed.constructionState.set(row.getDouble("from"),row.getDouble("to"),ArConstructionState.State.valueOf(row.getString("state")),row.getDouble("fillHeight"),row.getDouble("to"));}
            catch(IllegalArgumentException ex){throw new org.json.JSONException("Ungültiger Bauzustand");}
        }
        parsed.nextRouteDepth=in.optDouble("nextRouteDepth",0);if(!Double.isFinite(parsed.nextRouteDepth)||parsed.nextRouteDepth<0||parsed.nextRouteDepth>100)parsed.nextRouteDepth=0;
        parsed.routeDepths.clear();org.json.JSONArray depths=in.optJSONArray("routeDepths");if(depths!=null)for(int j=0;j<depths.length();j++){double d=depths.optDouble(j,0);parsed.routeDepths.add(Double.isFinite(d)&&d>=0&&d<=100?d:0);}
        parsed.nextRouteWidth=in.optDouble("nextRouteWidth",Double.NaN);
        if(!Double.isFinite(parsed.nextRouteWidth)||parsed.nextRouteWidth<=0||parsed.nextRouteWidth>100)parsed.nextRouteWidth=Double.NaN;
        parsed.routeWidths.clear();org.json.JSONArray widths=in.optJSONArray("routeWidths");
        if(widths!=null)for(int j=0;j<widths.length();j++){double w=widths.optDouble(j,Double.NaN);if(!Double.isFinite(w)||w<=0||w>100)break;parsed.routeWidths.add(w);}
        org.json.JSONObject profiles=in.optJSONObject("segmentProfiles");if(profiles!=null){java.util.Iterator<String> keys=profiles.keys();while(keys.hasNext()){String key=keys.next();String raw=profiles.getString(key);org.json.JSONObject p=new org.json.JSONObject(raw);double w=p.getDouble("width"),h=p.getDouble("depth");if(Double.isFinite(w)&&Double.isFinite(h)&&w>0&&h>0&&w<=100&&h<=100)parsed.segmentProfiles.put(key,raw);}}
        org.json.JSONObject surfaces=in.optJSONObject("segmentSurfaces");if(surfaces!=null){java.util.Iterator<String> keys=surfaces.keys();while(keys.hasNext()){String key=keys.next(),value=surfaces.optString(key);if(java.util.Arrays.asList("Asphalt","Pflaster","Rasen","Unbekannt").contains(value))parsed.segmentSurfaces.put(key,value);}}
        org.json.JSONObject cuts=in.optJSONObject("segmentCuts");if(cuts!=null){java.util.Iterator<String> keys=cuts.keys();while(keys.hasNext()){String key=keys.next();org.json.JSONArray values=cuts.getJSONArray(key);double l=values.getDouble(0),r=values.getDouble(1);if(Double.isFinite(l)&&Double.isFinite(r)&&l>=0&&r>=0&&l<=100&&r<=100)parsed.segmentCuts.put(key,new double[]{l,r});}}
        parsed.scale=savedScale;parsed.controlMeasured=measured;parsed.controlReference=reference;
        // Parse all potentially malformed metadata before mutating this measurement.
        reset();areaCorners.addAll(parsed.areaCorners);areaClosed=parsed.areaClosed;for(ArConstructionState.Range range:parsed.constructionState.snapshot())constructionState.set(range.from,range.to,range.state,range.fillHeight,range.to);fittings.addAll(parsed.fittings);utilities.addAll(parsed.utilities);points.addAll(parsed.points);helpers.addAll(parsed.helpers);objects.addAll(parsed.objects);references.addAll(parsed.references);referenceMarkers.putAll(parsed.referenceMarkers);names.putAll(parsed.names);objectDimensions.putAll(parsed.objectDimensions);
        nextRouteDepth=parsed.nextRouteDepth;routeDepths.addAll(parsed.routeDepths);
        nextRouteWidth=parsed.nextRouteWidth;routeWidths.addAll(parsed.routeWidths);
        segmentProfiles.putAll(parsed.segmentProfiles);segmentSurfaces.putAll(parsed.segmentSurfaces);segmentCuts.putAll(parsed.segmentCuts);
        scale=parsed.scale;controlMeasured=parsed.controlMeasured;controlReference=parsed.controlReference;
        interrupted=hasSpatialObservations();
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
