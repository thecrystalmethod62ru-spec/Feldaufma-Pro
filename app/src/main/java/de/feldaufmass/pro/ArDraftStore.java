package de.feldaufmass.pro;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;

/** Project-local persistence. Never loads a draft into an active coordinate frame. */
final class ArDraftStore {
    static final String KEY="arDraftV1";
    private final SharedPreferences preferences;
    ArDraftStore(Context context,String projectId){
        if(projectId==null||projectId.isEmpty())throw new IllegalArgumentException("Projekt fehlt");
        preferences=context.getSharedPreferences("legacy".equals(projectId)?"MainActivity":"project_"+projectId,Context.MODE_PRIVATE);
    }
    private static final String VISUAL_SCOPE_KEY="arVisualMapScopeV1";
    private static final String LEARNING_KEY="arRecoveryLearningV1";
    ArLearningHistory loadLearningHistory(){return ArLearningHistory.decode(preferences.getString(LEARNING_KEY,null));}
    private static final String TRAINING_KEY="arRecoveryTrainingV1";
    ArTrainingDataset loadTrainingDataset(){return ArTrainingDataset.decode(preferences.getString(TRAINING_KEY,null));}
    void saveLearningHistory(ArLearningHistory history,ArTrainingDataset training){
        preferences.edit().putString(LEARNING_KEY,history.encode()).putString(TRAINING_KEY,training.encode()).apply();
    }
    private static final String VISUAL_HISTORY_KEY="arVisualMapHistoryV1";
    private static final String VISUAL_BASELINE_KEY="arVisualOriginalBaselineV1";
    private static final String VISUAL_RELATION_KEY="arVisualRelationV1";
    /** Only persist a historical comparison against the exact durable draft. */
    synchronized boolean saveVisualRelation(String scope,ArMeasure measure,com.google.ar.core.Pose provisionalToOriginal,
            double spread,double displacement,ArReconciliationPolicy.Decision decision) throws org.json.JSONException{
        String raw=preferences.getString(KEY,null),baseline=preferences.getString(VISUAL_BASELINE_KEY,null);
        if(raw==null||baseline==null||!scope.equals(visualMapScope())||!sameJson(new JSONObject(raw),measure.draft()))return false;
        ArMapRelationRecord record=new ArMapRelationRecord(scope,ArMapRelationRecord.fingerprint(raw),ArMapRelationRecord.fingerprint(baseline),
            provisionalToOriginal,spread,displacement,System.currentTimeMillis(),decision);
        return preferences.edit().putString(VISUAL_RELATION_KEY,record.json().toString()).commit();
    }
    ArMapRelationRecord loadVisualRelation() throws org.json.JSONException{
        String raw=preferences.getString(VISUAL_RELATION_KEY,null);
        if(raw==null)return null;
        ArMapRelationRecord record=ArMapRelationRecord.read(new JSONObject(raw));
        return record.matches(visualMapScope(),preferences.getString(KEY,null),preferences.getString(VISUAL_BASELINE_KEY,null))?record:null;
    }
    ArMeasure loadVisualOriginalBaseline() throws org.json.JSONException {
        String raw=preferences.getString(VISUAL_BASELINE_KEY,null);
        if(raw==null)return null;
        ArMeasure baseline=new ArMeasure();baseline.restoreDraft(new JSONObject(raw));return baseline;
    }
    String visualMapScope(){return preferences.getString(VISUAL_SCOPE_KEY,ArReferenceMapScope.ORIGINAL);}
    /** Commit before any new capture is permitted. Preserve old map identifiers for later reconciliation. */
    synchronized boolean beginManualVisualMap(String scope,ArMeasure saved) throws org.json.JSONException {
        if(!ArReferenceMapScope.provisional(scope))return false;
        ArReferenceMapScope.key("validation",scope);
        java.util.Set<String> history=new java.util.HashSet<>(preferences.getStringSet(VISUAL_HISTORY_KEY,java.util.Collections.emptySet()));
        String previous=visualMapScope();history.add(previous);
        SharedPreferences.Editor editor=preferences.edit().remove(VISUAL_RELATION_KEY).putString(VISUAL_SCOPE_KEY,scope).putStringSet(VISUAL_HISTORY_KEY,history);
        if(ArReferenceMapScope.ORIGINAL.equals(previous)){
            if(saved==null||!saved.hasSpatialObservations())return false;
            editor.putString(VISUAL_BASELINE_KEY,saved.draft().toString());
        }
        return editor.commit();
    }
    boolean hasOriginalVisualMapHistory(){
        return preferences.getStringSet(VISUAL_HISTORY_KEY,java.util.Collections.emptySet()).contains(ArReferenceMapScope.ORIGINAL);
    }
    synchronized boolean restoreVisualMapScope(String expected,String previous){
        if(!visualMapScope().equals(expected))return false;
        ArReferenceMapScope.key("validation",previous);
        SharedPreferences.Editor editor=preferences.edit().remove(VISUAL_RELATION_KEY).putString(VISUAL_SCOPE_KEY,previous);
        if(ArReferenceMapScope.ORIGINAL.equals(previous))editor.remove(VISUAL_BASELINE_KEY);
        return editor.commit();
    }
    private static final String ROUTE_CORRECTION_KEY="arRouteCorrectionV1";
    /** Rigid correction expressed in the saved project frame, not camera coordinates. */
    boolean saveRouteCorrection(double dx,double dy,double dz,double yaw,double pivotX,double pivotZ) throws org.json.JSONException {
        if(!exists())return false;
        for(double v:new double[]{dx,dy,dz,yaw,pivotX,pivotZ})
            if(!Double.isFinite(v))return false;
        JSONObject correction=new JSONObject().put("dx",dx).put("dy",dy).put("dz",dz)
            .put("yaw",yaw).put("pivotX",pivotX).put("pivotZ",pivotZ);
        return preferences.edit().putString(ROUTE_CORRECTION_KEY,correction.toString()).commit();
    }
    JSONObject loadRouteCorrection() throws org.json.JSONException {
        if(!exists())return null;
        String raw=preferences.getString(ROUTE_CORRECTION_KEY,null);
        if(raw==null)return null;
        JSONObject correction=new JSONObject(raw);
        for(String key:new String[]{"dx","dy","dz","yaw","pivotX","pivotZ"})
            if(!Double.isFinite(correction.getDouble(key)))throw new org.json.JSONException("Ungültige Trassenkorrektur");
        return correction;
    }
    boolean clearRouteCorrection(){
        return preferences.edit().remove(ROUTE_CORRECTION_KEY).commit();
    }
    private static final String CLOUD_KEY="arCloudReferenceV1";
    private static final String POINT_CLOUD_KEY="arPointCloudReferencesV1";
    JSONObject loadPointCloudReference(String pointId) throws org.json.JSONException {
        JSONObject all=new JSONObject(preferences.getString(POINT_CLOUD_KEY,"{}"));
        JSONObject ref=all.optJSONObject(pointId);
        return ref!=null&&ref.optLong("expiresAt")>System.currentTimeMillis()?ref:null;
    }
    boolean savePointCloudReference(ArMeasure measure,String pointId,String anchorId,float[] translation,float[] rotation,long expiresAt) throws org.json.JSONException {
        if(measure==null||measure.isInterrupted()||pointId==null||anchorId==null||anchorId.trim().isEmpty()||translation==null||translation.length!=3||rotation==null||rotation.length!=4||expiresAt<=System.currentTimeMillis())return false;
        if(!measure.references().stream().anyMatch(p->pointId.equals(p.id)))return false;
        org.json.JSONArray t=new org.json.JSONArray(),q=new org.json.JSONArray();
        double norm=0;
        for(float v:translation){if(!Float.isFinite(v))return false;t.put((double)v);}
        for(float v:rotation){if(!Float.isFinite(v))return false;q.put((double)v);norm+=v*v;}
        if(Math.abs(norm-1)>0.01)return false;
        JSONObject all=new JSONObject(preferences.getString(POINT_CLOUD_KEY,"{}"));
        all.put(pointId,new JSONObject().put("id",anchorId).put("translation",t).put("rotation",q).put("expiresAt",expiresAt));
        return preferences.edit().putString(KEY,measure.draft().toString()).putString(POINT_CLOUD_KEY,all.toString()).commit();
    }

    boolean saveCloudReference(ArMeasure measure, String anchorId, float[] translation, float[] rotation, long expiresAt) throws org.json.JSONException {
        if(measure==null||!measure.hasObservations()||measure.isInterrupted()||anchorId==null||anchorId.trim().isEmpty()||translation==null||translation.length!=3||rotation==null||rotation.length!=4||expiresAt<=System.currentTimeMillis())return false;
        org.json.JSONArray t=new org.json.JSONArray(), q=new org.json.JSONArray();
        double norm=0;
        for(float v:translation){if(!Float.isFinite(v))return false;t.put((double)v);}
        for(float v:rotation){if(!Float.isFinite(v))return false;q.put((double)v);norm+=v*v;}
        if(Math.abs(norm-1)>0.01)return false;
        JSONObject reference=new JSONObject().put("id",anchorId).put("translation",t).put("rotation",q).put("expiresAt",expiresAt);
        return preferences.edit().putString(KEY,measure.draft().toString()).putString(CLOUD_KEY,reference.toString()).commit();
    }
    JSONObject loadCloudReference() throws org.json.JSONException {
        if(!exists())return null;
        String raw=preferences.getString(CLOUD_KEY,null);
        if(raw==null)return null;
        JSONObject reference=new JSONObject(raw);
        return reference.getLong("expiresAt")>System.currentTimeMillis()?reference:null;
    }
    // Count only distinct IDs separated by at least 1 m from the primary.
    int cloudCoverage(ArMeasure measure) throws org.json.JSONException {
        JSONObject primary=loadCloudReference();
        if(primary==null)return 0;
        org.json.JSONArray p=primary.getJSONArray("translation");
        for(ArMeasure.Point point:measure.references()){
            JSONObject other=loadPointCloudReference(point.id);
            if(other==null||primary.getString("id").equals(other.getString("id")))continue;
            org.json.JSONArray q=other.getJSONArray("translation");
            double x=p.getDouble(0)-q.getDouble(0),y=p.getDouble(1)-q.getDouble(1),z=p.getDouble(2)-q.getDouble(2);
            if(x*x+y*y+z*z>=1.0)return 2;
        }
        return 1;
    }
    boolean clearCloudReference(){return preferences.edit().remove(CLOUD_KEY).remove(POINT_CLOUD_KEY).commit();}
    boolean matchesDraft(ArMeasure measure) throws org.json.JSONException {
        String raw=preferences.getString(KEY,null);
        return raw!=null&&sameJson(new JSONObject(raw),measure.draft());
    }
    boolean exists(){return preferences.contains(KEY);}
    boolean save(ArMeasure measure) throws org.json.JSONException {
        if(!measure.hasObservations())return false;
        return preferences.edit().putString(KEY,measure.draft().toString()).commit();
    }
    ArMeasure load() throws org.json.JSONException {
        String raw=preferences.getString(KEY,null);
        if(raw==null)return null;
        ArMeasure measure=new ArMeasure();
        measure.restoreDraft(new JSONObject(raw));
        return measure;
    }
    private static String photoKey(String id){
        if(id==null||!id.matches("[A-Za-z0-9_-]{1,80}"))throw new IllegalArgumentException("Ungültige Referenz-ID");
        return "arReferencePhoto:"+id;
    }
    /** Project-local JPEG, keyed by immutable point ID. Small images only. */
    boolean savePhoto(String id,byte[] jpeg){
        if(jpeg==null||jpeg.length==0||jpeg.length>1024*1024)return false;
        byte[] stored=jpeg;
        // Only recompress larger images; keep the original if decoding or compression fails.
        if(jpeg.length>192*1024){
            android.graphics.Bitmap bitmap=null,scaled=null;
            try{
                bitmap=android.graphics.BitmapFactory.decodeByteArray(jpeg,0,jpeg.length);
                if(bitmap!=null){
                    int longest=Math.max(bitmap.getWidth(),bitmap.getHeight());
                    if(longest>1280){
                        double factor=1280.0/longest;
                        scaled=android.graphics.Bitmap.createScaledBitmap(bitmap,Math.max(1,(int)Math.round(bitmap.getWidth()*factor)),Math.max(1,(int)Math.round(bitmap.getHeight()*factor)),true);
                    }else scaled=bitmap;
                    java.io.ByteArrayOutputStream output=new java.io.ByteArrayOutputStream();
                    if(scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG,82,output)){
                        byte[] candidate=output.toByteArray();
                        if(candidate.length>0&&candidate.length<jpeg.length)stored=candidate;
                    }
                }
            }catch(RuntimeException ignored){
                // Retain original reference photo.
            }finally{
                if(scaled!=null&&scaled!=bitmap)scaled.recycle();
                if(bitmap!=null)bitmap.recycle();
            }
        }
        return preferences.edit().putString(photoKey(id),android.util.Base64.encodeToString(stored,android.util.Base64.NO_WRAP)).commit();
    }
    byte[] loadPhoto(String id){
        String value=preferences.getString(photoKey(id),null);
        if(value==null)return null;
        return android.util.Base64.decode(value,android.util.Base64.NO_WRAP);
    }
    boolean removePhoto(String id){return preferences.edit().remove(photoKey(id)).commit();}
    boolean saveSections(String json){return preferences.edit().putString("arTrenchSectionsV1",json).commit();}
    String loadSections(){return preferences.getString("arTrenchSectionsV1","[]");}
    boolean saveSectionCorrection(String sectionKey,JSONObject correction){
        if(sectionKey==null||sectionKey.isEmpty()||correction==null)return false;
        return preferences.edit().putString("arSectionCorrection:"+sectionKey,correction.toString()).commit();
    }
    JSONObject loadSectionCorrection(String sectionKey)throws org.json.JSONException{
        String raw=preferences.getString("arSectionCorrection:"+sectionKey,null);
        return raw==null?null:new JSONObject(raw);
    }
    boolean removeSectionCorrection(String sectionKey){
        return preferences.edit().remove("arSectionCorrection:"+sectionKey).commit();
    }
    org.json.JSONArray loadControlHistory() throws org.json.JSONException {return new org.json.JSONArray(preferences.getString("arControlHistoryV1","[]"));}
    synchronized boolean appendControlHistory(ArMeasure measure,double measured,double reference,String startId,String endId){
        try{
            org.json.JSONArray rows=new org.json.JSONArray(preferences.getString("arControlHistoryV1","[]"));
            rows.put(new JSONObject().put("time",System.currentTimeMillis()).put("measured",measured).put("reference",reference).put("factor",reference/measured).put("startId",startId).put("endId",endId));
            JSONObject draft=measure.draft().put("scale",ArMeasure.controlScale(measured,reference)).put("controlMeasured",measured).put("controlReference",reference);
            return preferences.edit().putString(KEY,draft.toString()).putString("arControlHistoryV1",rows.toString()).commit();
        }catch(org.json.JSONException ex){return false;}
    }
    private static final String COVER_KEY="arCoverObservationsV1";
    org.json.JSONArray loadCoverObservations() throws org.json.JSONException {
        return new org.json.JSONArray(preferences.getString(COVER_KEY,"[]"));
    }
    synchronized boolean appendCoverObservation(ArMeasure measure,String targetId,double depth,double offset,double registrationError){
        if(measure.isInterrupted()||targetId==null||!Double.isFinite(depth)||depth<=0||!Double.isFinite(offset)||offset<0||offset>0.20)return false;
        try{
            org.json.JSONArray rows=loadCoverObservations();
            JSONObject row=new JSONObject().put("time",System.currentTimeMillis()).put("targetId",targetId).put("verticalSeparation",depth).put("horizontalOffset",offset).put("scale",measure.scale()).put("source","AR_ESTIMATE");
            if(Double.isFinite(registrationError))row.put("registrationError",registrationError);
            rows.put(row);
            return preferences.edit().putString(KEY,measure.draft().toString()).putString(COVER_KEY,rows.toString()).commit();
        }catch(org.json.JSONException e){return false;}
    }
    private static final String INVENTORY_KEY="arInventorySnapshotsV1";
    synchronized boolean archiveInventory(ArMeasure measure) throws org.json.JSONException {
        if(measure.isInterrupted()||!measure.hasObservations())return false;
        org.json.JSONArray snapshots=loadInventory();
        JSONObject photos=new JSONObject();
        for(ArMeasure.Point point:measure.references()){
            String photo=preferences.getString(photoKey(point.id),null);
            if(photo!=null)photos.put(point.id,photo);
        }
        JSONObject corrections=new JSONObject();
        for(java.util.Map.Entry<String,?> entry:preferences.getAll().entrySet()){
            if(entry.getKey().startsWith("arSectionCorrection:")&&entry.getValue() instanceof String){
                corrections.put(entry.getKey().substring("arSectionCorrection:".length()),new JSONObject((String)entry.getValue()));
            }
        }
        // Avoid duplicate snapshots when the entire measurement and its attachments are unchanged.
        JSONObject candidate=new JSONObject().put("draft",measure.draft()).put("referencePhotos",photos)
                .put("trenchSections",new org.json.JSONArray(loadSections())).put("sectionCorrections",corrections).put("controlHistory",loadControlHistory()).put("coverObservations",loadCoverObservations());
        JSONObject cloudReference=loadCloudReference();
        if(cloudReference!=null)candidate.put("cloudReference",cloudReference);
        if(snapshots.length()>0){
            JSONObject last=new JSONObject(snapshots.getJSONObject(snapshots.length()-1).toString());
            last.remove("time");
            if(sameJson(last,candidate))return true;
        }
        snapshots.put(candidate.put("time",System.currentTimeMillis()));
        return preferences.edit().putString(INVENTORY_KEY,snapshots.toString()).commit();
    }
    static boolean sameJson(Object a,Object b) throws org.json.JSONException {
        if(a instanceof JSONObject&&b instanceof JSONObject){
            JSONObject x=(JSONObject)a,y=(JSONObject)b;
            if(x.length()!=y.length())return false;
            java.util.Iterator<String> keys=x.keys();
            while(keys.hasNext()){String k=keys.next();if(!y.has(k)||!sameJson(x.get(k),y.get(k)))return false;}
            return true;
        }
        if(a instanceof org.json.JSONArray&&b instanceof org.json.JSONArray){
            org.json.JSONArray x=(org.json.JSONArray)a,y=(org.json.JSONArray)b;
            if(x.length()!=y.length())return false;
            for(int i=0;i<x.length();i++)if(!sameJson(x.get(i),y.get(i)))return false;
            return true;
        }
        if(a instanceof Number&&b instanceof Number)
            return ((Number)a).doubleValue()==((Number)b).doubleValue();
        return java.util.Objects.equals(a,b);
    }
    org.json.JSONArray loadInventory() throws org.json.JSONException {
        return new org.json.JSONArray(preferences.getString(INVENTORY_KEY,"[]"));
    }
    /** Restore only into an empty draft; the archive remains immutable.
     * The caller must register reference points before enabling AR tracking.
     */
    synchronized boolean restoreInventory(int index) throws org.json.JSONException {
        if(exists())return false;
        JSONObject row=loadInventory().getJSONObject(index);
        JSONObject draft=row.getJSONObject("draft");
        ArMeasure validation=new ArMeasure();
        validation.restoreDraft(draft);
        if(!validation.hasObservations())return false;
        SharedPreferences.Editor editor=preferences.edit();
        for(String key:preferences.getAll().keySet()){
            if(key.startsWith("arReferencePhoto:")||key.startsWith("arSectionCorrection:"))editor.remove(key);
        }
        editor.remove(CLOUD_KEY).remove(VISUAL_RELATION_KEY).remove(VISUAL_BASELINE_KEY).putString(KEY,draft.toString());
        JSONObject archivedReference=row.optJSONObject("cloudReference");
        if(archivedReference!=null&&archivedReference.optLong("expiresAt",0)>System.currentTimeMillis()
                &&!archivedReference.optString("id","").trim().isEmpty()){
            editor.putString(CLOUD_KEY,archivedReference.toString());
        }
        org.json.JSONArray sections=row.optJSONArray("trenchSections"), controls=row.optJSONArray("controlHistory");
        editor.putString("arTrenchSectionsV1",sections==null?"[]":sections.toString());
        editor.putString("arControlHistoryV1",controls==null?"[]":controls.toString());
        org.json.JSONArray cover=row.optJSONArray("coverObservations");
        editor.putString(COVER_KEY,cover==null?"[]":cover.toString());
        JSONObject corrections=row.optJSONObject("sectionCorrections"),photos=row.optJSONObject("referencePhotos");
        if(corrections!=null){
            java.util.Iterator<String> keys=corrections.keys();
            while(keys.hasNext()){
                String key=keys.next();
                editor.putString("arSectionCorrection:"+key,corrections.getJSONObject(key).toString());
            }
        }
        if(photos!=null){
            java.util.Iterator<String> keys=photos.keys();
            while(keys.hasNext()){
                String id=keys.next();
                editor.putString(photoKey(id),photos.getString(id));
            }
        }
        return editor.commit();
    }
    boolean clear(){
        SharedPreferences.Editor editor=preferences.edit().remove(VISUAL_RELATION_KEY).remove(VISUAL_BASELINE_KEY).remove(KEY).remove(CLOUD_KEY).remove(POINT_CLOUD_KEY).remove(ROUTE_CORRECTION_KEY).remove("arTrenchSectionsV1").remove("arControlHistoryV1").remove(COVER_KEY);
        for(String key:preferences.getAll().keySet())if(key.startsWith("arReferencePhoto:")||key.startsWith("arSectionCorrection:"))editor.remove(key);
        return editor.commit();
    }
}
