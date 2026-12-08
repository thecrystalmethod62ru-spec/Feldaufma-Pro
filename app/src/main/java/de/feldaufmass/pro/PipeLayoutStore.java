package de.feldaufmass.pro;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.List;

public final class PipeLayoutStore {
    static final String KEY="metricMultiPipeLayoutV1";
    static final String SECTION_KEY="metricSectionPipeLayoutsV1";
    private final SharedPreferences prefs;
    private final String sectionKey;
    public PipeLayoutStore(SharedPreferences prefs){this(prefs,SECTION_KEY);}
    private PipeLayoutStore(SharedPreferences prefs,String key){this.prefs=prefs;this.sectionKey=key;}
    static PipeLayoutStore planningProfile(SharedPreferences prefs){
        return new PipeLayoutStore(prefs,"plannedCrossSectionV1");
    }
    public List<PipeLayout.Pipe> load() throws JSONException {
        return decode(prefs.getString(KEY,"[]"));
    }
    static List<PipeLayout.Pipe> decode(String json) throws JSONException {
        JSONArray array=new JSONArray(json);
        List<PipeLayout.Pipe> result=new ArrayList<>();
        for(int i=0;i<array.length();i++){
            JSONObject p=array.getJSONObject(i);
            result.add(new PipeLayout.Pipe(p.getString("name"),p.getDouble("offset"),p.getDouble("diameter"),p.getDouble("wall"),p.getDouble("bedding"),p.optDouble("minGap",0),p.optDouble("minCover",0),p.optBoolean("fixed",false),p.optString("soleId",null),p.optString("utilityId",null),p.optString("catalogKey",null)));
        }
        return result;
    }
    static JSONArray encode(List<PipeLayout.Pipe> pipes) throws JSONException {
        JSONArray array=new JSONArray();
        for(PipeLayout.Pipe p:pipes){
            JSONObject o=new JSONObject();
            o.put("name",p.name);o.put("offset",p.offset);o.put("diameter",p.diameter);
            o.put("wall",p.wall);o.put("bedding",p.bedding);o.put("minGap",p.minGap);o.put("minCover",p.minCover);o.put("fixed",p.fixed);if(p.soleId!=null)o.put("soleId",p.soleId);if(p.utilityId!=null)o.put("utilityId",p.utilityId);if(p.catalogKey!=null)o.put("catalogKey",p.catalogKey);array.put(o);
        }
        return array;
    }
    public void save(List<PipeLayout.Pipe> pipes) throws JSONException {
        if(!prefs.edit().putString(KEY,encode(pipes).toString()).commit())
            throw new IllegalStateException("Rohrprofil konnte nicht gespeichert werden");
    }
    public void saveSection(double from,double to,double width,double depth,List<PipeLayout.Pipe> pipes) throws JSONException {
        saveSectionWithSurfaces(from,to,width,depth,pipes,null);
    }
    void saveSectionWithSurfaces(double from,double to,double width,double depth,List<PipeLayout.Pipe> pipes,JSONArray surfaces) throws JSONException {
        saveSectionWithSurfaces(from,to,width,depth,pipes,surfaces,null);
    }
    void saveSectionWithSlope(double from,double to,double width,double depth,List<PipeLayout.Pipe> pipes,double angle) throws JSONException {
        TrenchGeometry.sideRun(0,angle);saveSectionWithSurfaces(from,to,width,depth,pipes,null,angle);
    }
    static double slope(JSONObject row,double fallback){double angle=row==null?fallback:row.optDouble("slopeAngle",fallback);return Double.isFinite(angle)&&angle>=45&&angle<=90?angle:90;}
    private void saveSectionWithSurfaces(double from,double to,double width,double depth,List<PipeLayout.Pipe> pipes,JSONArray surfaces,Double angle) throws JSONException {
        saveSectionInternal(from,to,width,depth,pipes,surfaces,angle,null);
    }
    /** Persist independent outer slopes through the existing geometry codec, including single-sole profiles. */
    void saveSectionWithIndependentSlopes(double from,double to,SteppedTrenchGeometry geometry,List<PipeLayout.Pipe> pipes,JSONArray surfaces) throws JSONException {
        if(geometry==null||geometry.soles.size()!=1)throw new IllegalArgumentException("Genau eine Grabensohle erforderlich");
        saveSectionInternal(from,to,geometry.bottomWidth(),geometry.maxDepth(),pipes,surfaces,null,geometry);
    }
    void saveSteppedSection(double from,double to,SteppedTrenchGeometry geometry,List<PipeLayout.Pipe> pipes) throws JSONException {
        saveSectionInternal(from,to,geometry.bottomWidth(),geometry.maxDepth(),pipes,null,null,geometry);
    }
    /** Unpositioned measured utilities belong to the destination section, not its template. */
    static void retainPendingUtilities(JSONObject previous,JSONObject destination) throws JSONException {
        destination.remove("pendingArUtilities");
        if(previous==null)return;
        JSONArray pending=previous.optJSONArray("pendingArUtilities");
        if(pending==null)return;
        JSONArray pipes=destination.optJSONArray("pipes"),remaining=new JSONArray();
        java.util.Set<String> assigned=new java.util.HashSet<>(),seen=new java.util.HashSet<>();
        if(pipes!=null)for(int i=0;i<pipes.length();i++){
            JSONObject pipe=pipes.optJSONObject(i);
            if(pipe!=null){String id=pipe.optString("utilityId","");if(!id.isEmpty())assigned.add(id);}
        }
        for(int i=0;i<pending.length();i++){
            JSONObject utility=pending.optJSONObject(i);
            if(utility==null)continue;
            String id=utility.optString("utilityId","");
            if(!id.isEmpty()&&!assigned.contains(id)&&seen.add(id))
                remaining.put(new JSONObject(utility.toString()));
        }
        destination.put("pendingArUtilities",remaining);
    }
    private void saveSectionInternal(double from,double to,double width,double depth,List<PipeLayout.Pipe> pipes,JSONArray surfaces,Double angle,SteppedTrenchGeometry geometry) throws JSONException {
        if(!Double.isFinite(from)||!Double.isFinite(to)||from<0||to<=from||!Double.isFinite(width)||width<=0||!Double.isFinite(depth)||depth<=0)
            throw new IllegalArgumentException("Ungültige Abschnittsmaße");
        JSONArray old=splitAtStations(new JSONArray(prefs.getString(sectionKey,"[]")),new double[]{from,to}), next=new JSONArray();
        double storedAngle=90;JSONObject existing=null;
        for(int i=0;i<old.length();i++){
            JSONObject row=old.getJSONObject(i);
            double a=row.getDouble("from"),b=row.getDouble("to");
            if(Math.abs(a-from)<1e-6&&Math.abs(b-to)<1e-6){storedAngle=slope(row,90);existing=row;continue;}
            if(from<b-1e-6&&to>a+1e-6)throw new IllegalArgumentException("Abschnitt enthält unterschiedliche gespeicherte Profile. Profilgrenzen zuerst prüfen.");
            next.put(row);
        }
        JSONObject row=new JSONObject();row.put("from",from);row.put("to",to);row.put("width",width);row.put("depth",depth);row.put("slopeAngle",angle==null?storedAngle:angle);row.put("pipes",encode(pipes));
        if(geometry!=null){SteppedProfileCodec.write(row,geometry);}
        else if(existing!=null&&existing.has(SteppedProfileCodec.KEY)){
            SteppedTrenchGeometry previous=SteppedProfileCodec.read(existing);
            if(Math.abs(width-previous.bottomWidth())>1e-8||Math.abs(depth-previous.maxDepth())>1e-8)
                throw new IllegalArgumentException("Bitte die einzelnen Sohlenmaße bearbeiten.");
            SteppedProfileCodec.write(row,new SteppedTrenchGeometry(previous.soles,angle==null?previous.leftAngle:angle,angle==null?previous.rightAngle:angle,previous.transitionAngles));
        }
        if(existing!=null&&existing.has(FillSectionCodec.KEY))row.put(FillSectionCodec.KEY,existing.get(FillSectionCodec.KEY));
        if(existing!=null&&existing.has(FillSectionCodec.SOLE_KEY))row.put(FillSectionCodec.SOLE_KEY,existing.get(FillSectionCodec.SOLE_KEY));
        retainPendingUtilities(existing,row);
        FillSectionCodec.reconcileGeometry(row);
        next.put(row);
        SharedPreferences.Editor editor=prefs.edit().putString(sectionKey,next.toString());
        if(surfaces!=null)editor.putString("segments",surfaces.toString());
        if(!editor.commit())throw new IllegalStateException("Abschnitt konnte nicht gespeichert werden");
    }
    public void deleteSection(double from,double to) throws JSONException {
        JSONArray rows=sections(),next=new JSONArray();boolean found=false;
        for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(Math.abs(row.getDouble("from")-from)<1e-6&&Math.abs(row.getDouble("to")-to)<1e-6){found=true;continue;}next.put(row);}
        if(!found)throw new IllegalArgumentException("Abschnitt nicht gefunden");
        if(!prefs.edit().putString(sectionKey,next.toString()).commit())throw new IllegalStateException("Löschen fehlgeschlagen");
    }
    /** Align existing profiles to measured vertices without dropping any profile data. */
    synchronized void alignMeasuredBoundaries(double[] stations) throws JSONException {
        JSONArray before=sections();
        JSONArray after=splitAtStations(before,stations);
        if(!before.toString().equals(after.toString())&&!restoreSectionSnapshot(before.toString(),after.toString()))
            throw new IllegalStateException("Abschnitte wurden geändert. Bitte erneut öffnen.");
    }
    /** Remap station ranges without changing profile attributes. Reject ambiguous overlaps. */
    static JSONArray remapSections(JSONArray rows, double[] oldStations, double[] newStations) throws JSONException {
        if(oldStations.length!=newStations.length||oldStations.length<2)throw new IllegalArgumentException("Ungültige Stationsgrenzen");
        for(int i=0;i<oldStations.length;i++){
            if(!Double.isFinite(oldStations[i])||!Double.isFinite(newStations[i])||(i>0&&(oldStations[i]<=oldStations[i-1]||newStations[i]<=newStations[i-1])))throw new IllegalArgumentException("Ungültige Stationsgrenzen");
        }
        JSONArray result=new JSONArray(rows.toString());
        for(int i=0;i<result.length();i++){
            JSONObject row=result.getJSONObject(i);
            double from=remapStation(row.getDouble("from"),oldStations,newStations),to=remapStation(row.getDouble("to"),oldStations,newStations);
            if(to<=from)throw new IllegalArgumentException("Ungültiger Abschnitt");
            for(int j=0;j<i;j++){
                JSONObject previous=result.getJSONObject(j);
                if(from<previous.getDouble("to")-1e-8&&to>previous.getDouble("from")+1e-8)throw new IllegalArgumentException("Abschnitte überlappen");
            }
            row.put("from",from).put("to",to);
        }
        return result;
    }
    /** Split ranges at measured route vertices, preserving all profile attributes. */
    static JSONArray splitAtStations(JSONArray rows,double[] stations) throws JSONException {
        JSONArray result=new JSONArray();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            double from=row.getDouble("from"),to=row.getDouble("to"),cursor=from;
            if(!Double.isFinite(from)||!Double.isFinite(to)||to<=from)throw new IllegalArgumentException("Ungültiger Abschnitt");
            for(double station:stations){
                if(station<=cursor+1e-9||station>=to-1e-9)continue;
                result.put(new JSONObject(row.toString()).put("from",cursor).put("to",station));
                cursor=station;
            }
            result.put(new JSONObject(row.toString()).put("from",cursor).put("to",to));
        }
        return result;
    }
    private static double remapStation(double value,double[] oldStations,double[] newStations){
        if(!Double.isFinite(value)||value<oldStations[0]-1e-8||value>oldStations[oldStations.length-1]+1e-8)throw new IllegalArgumentException("Station außerhalb der Trasse");
        value=Math.max(oldStations[0],Math.min(oldStations[oldStations.length-1],value));
        for(int i=1;i<oldStations.length;i++)if(value<=oldStations[i]){
            if(value==oldStations[i])return newStations[i];
            double fraction=(value-oldStations[i-1])/(oldStations[i]-oldStations[i-1]);
            return newStations[i-1]+fraction*(newStations[i]-newStations[i-1]);
        }
        throw new IllegalArgumentException("Station außerhalb der Trasse");
    }
    synchronized void saveSoleFillLayers(java.util.Map<Integer,java.util.Map<String,java.util.List<FillLayerOrder.Layer>>> templates,String expectedSections) throws JSONException {
        JSONArray current=sections();
        if(!current.toString().equals(expectedSections))throw new IllegalStateException("Abschnitte wurden geändert. Bitte erneut öffnen.");
        JSONArray next=FillSectionCodec.applySoles(current,templates);
        if(!prefs.edit().putString(sectionKey,next.toString()).commit())throw new IllegalStateException("Schichtaufbau konnte nicht gespeichert werden");
    }
    synchronized void saveFillLayers(java.util.Map<Integer,java.util.List<FillLayerOrder.Layer>> templates,String expectedSections) throws JSONException {
        JSONArray current=sections();
        if(!current.toString().equals(expectedSections))throw new IllegalStateException("Abschnitte wurden geändert. Bitte erneut öffnen.");
        JSONArray next=FillSectionCodec.apply(current,templates);
        if(!prefs.edit().putString(sectionKey,next.toString()).commit())throw new IllegalStateException("Schichtaufbau konnte nicht gespeichert werden");
    }
    /** Copy stored cross-section geometry and fill stacks, preserving destination station ranges.
     * Utility bindings and surface sections are deliberately not transferred.
     */
    synchronized void copySectionProfile(double from,double to,List<double[]> targets,String expectedSections) throws JSONException {
        JSONArray current=sections();
        if(!current.toString().equals(expectedSections))throw new IllegalStateException("Abschnitte wurden geändert. Bitte erneut öffnen.");
        JSONObject source=null;
        for(int i=0;i<current.length();i++){
            JSONObject row=current.getJSONObject(i);
            if(Math.abs(row.getDouble("from")-from)<1e-6&&Math.abs(row.getDouble("to")-to)<1e-6){source=row;break;}
        }
        if(source==null)throw new IllegalArgumentException("Quellprofil nicht gespeichert");
        JSONArray next=new JSONArray(current.toString());
        for(double[] target:targets){
            if(target==null||target.length!=2||!Double.isFinite(target[0])||!Double.isFinite(target[1])||target[0]<0||target[1]<=target[0])throw new IllegalArgumentException("Ungültiger Zielabschnitt");
            if(Math.abs(target[0]-from)<1e-6&&Math.abs(target[1]-to)<1e-6)continue;
            int replace=-1;
            for(int i=0;i<next.length();i++){
                JSONObject row=next.getJSONObject(i);double a=row.getDouble("from"),b=row.getDouble("to");
                if(Math.abs(a-target[0])<1e-6&&Math.abs(b-target[1])<1e-6){replace=i;continue;}
                if(target[0]<b-1e-6&&target[1]>a+1e-6)throw new IllegalArgumentException("Zielabschnitt überschneidet vorhandenes Profil");
            }
            JSONObject copy=new JSONObject(source.toString()).put("from",target[0]).put("to",target[1]);
            JSONArray pipes=copy.getJSONArray("pipes");
            for(int i=0;i<pipes.length();i++)pipes.getJSONObject(i).remove("utilityId");
            retainPendingUtilities(replace<0?null:next.getJSONObject(replace),copy);
            if(replace<0)next.put(copy);else next.put(replace,copy);
        }
        if(!prefs.edit().putString(sectionKey,next.toString()).commit())throw new IllegalStateException("Profilübertragung fehlgeschlagen");
    }
    /** Partial transfer is restricted to identical geometry, including sole identifiers. */
    synchronized void copySectionComponents(double from,double to,List<double[]> targets,String expectedSections,boolean utilities,boolean fill) throws JSONException {
        if(!utilities&&!fill)throw new IllegalArgumentException("Keine Profilbestandteile ausgewählt");
        JSONArray current=sections();
        if(!current.toString().equals(expectedSections))throw new IllegalStateException("Abschnitte wurden geändert. Bitte erneut öffnen.");
        JSONObject source=null;
        for(int i=0;i<current.length();i++){JSONObject row=current.getJSONObject(i);if(Math.abs(row.getDouble("from")-from)<1e-6&&Math.abs(row.getDouble("to")-to)<1e-6){source=row;break;}}
        if(source==null)throw new IllegalArgumentException("Quellprofil nicht gespeichert");
        JSONArray next=new JSONArray(current.toString());
        for(double[] target:targets){
            JSONObject destination=null;
            for(int i=0;i<next.length();i++){JSONObject row=next.getJSONObject(i);if(Math.abs(row.getDouble("from")-target[0])<1e-6&&Math.abs(row.getDouble("to")-target[1])<1e-6){destination=row;break;}}
            if(destination==null)throw new IllegalArgumentException("Zielprofil nicht gespeichert");
            SteppedTrenchGeometry sg=SteppedProfileCodec.read(source),dg=SteppedProfileCodec.read(destination);
            boolean compatible=sg.soles.size()==dg.soles.size()&&Math.abs(sg.leftAngle-dg.leftAngle)<1e-8&&Math.abs(sg.rightAngle-dg.rightAngle)<1e-8;
            if(compatible)for(int j=0;j<sg.soles.size();j++){
                SteppedTrenchGeometry.Sole x=sg.soles.get(j),y=dg.soles.get(j);
                if(Math.abs(x.width-y.width)>1e-8||Math.abs(x.depth-y.depth)>1e-8||Math.abs(x.bedding-y.bedding)>1e-8)compatible=false;
                if(j<sg.transitionAngles.size()&&Math.abs(sg.transitionAngles.get(j)-dg.transitionAngles.get(j))>1e-8)compatible=false;
            }
            if(!compatible)throw new IllegalArgumentException("Grabengeometrie oder Sohlenzuordnung der Zielabschnitte stimmt nicht überein");
            java.util.Map<String,String> soleIds=new java.util.HashMap<>();
            for(int j=0;j<sg.soles.size();j++)soleIds.put(sg.soles.get(j).id,dg.soles.get(j).id);
            if(utilities){
                JSONArray pipes=new JSONArray(source.getJSONArray("pipes").toString());
                for(int i=0;i<pipes.length();i++){
                    JSONObject pipe=pipes.getJSONObject(i);pipe.remove("utilityId");
                    if(pipe.has("soleId")&&!pipe.isNull("soleId")){
                        String mapped=soleIds.get(pipe.getString("soleId"));
                        if(mapped==null)throw new IllegalArgumentException("Unbekannte Grabensohle der Leitung");
                        pipe.put("soleId",mapped);
                    }
                }
                destination.put("pipes",pipes);
            }
            if(fill){
                if(source.has(FillSectionCodec.KEY))destination.put(FillSectionCodec.KEY,source.get(FillSectionCodec.KEY));else destination.remove(FillSectionCodec.KEY);
                JSONObject layers=source.optJSONObject(FillSectionCodec.SOLE_KEY);
                if(layers==null)destination.remove(FillSectionCodec.SOLE_KEY);
                else{
                    JSONObject mapped=new JSONObject();
                    java.util.Iterator<String> keys=layers.keys();
                    while(keys.hasNext()){String key=keys.next(),id=soleIds.get(key);if(id==null)throw new IllegalArgumentException("Unbekannte Grabensohle der Verfüllung");mapped.put(id,layers.get(key));}
                    destination.put(FillSectionCodec.SOLE_KEY,mapped);
                }
            }
        }
        if(!prefs.edit().putString(sectionKey,next.toString()).commit())throw new IllegalStateException("Profilübertragung fehlgeschlagen");
    }
    /** Geometry-only transfer: refuse changes to populated profiles until compatibility can be validated. */
    synchronized void copySectionGeometry(double from,double to,List<double[]> targets,String expectedSections) throws JSONException {
        JSONArray current=sections();
        if(!current.toString().equals(expectedSections))throw new IllegalStateException("Abschnitte wurden geändert. Bitte erneut öffnen.");
        JSONObject source=null;
        for(int i=0;i<current.length();i++){JSONObject row=current.getJSONObject(i);if(Math.abs(row.getDouble("from")-from)<1e-6&&Math.abs(row.getDouble("to")-to)<1e-6){source=row;break;}}
        if(source==null)throw new IllegalArgumentException("Quellprofil nicht gespeichert");
        JSONArray next=new JSONArray(current.toString());
        for(double[] target:targets){
            JSONObject dst=null;
            for(int i=0;i<next.length();i++){JSONObject row=next.getJSONObject(i);if(Math.abs(row.getDouble("from")-target[0])<1e-6&&Math.abs(row.getDouble("to")-target[1])<1e-6){dst=row;break;}}
            if(dst==null)throw new IllegalArgumentException("Zielprofil nicht gespeichert");
            SteppedTrenchGeometry incoming=SteppedProfileCodec.read(source),previous=SteppedProfileCodec.read(dst);
            if(dst.has(FillSectionCodec.KEY)||dst.has(FillSectionCodec.SOLE_KEY))throw new IllegalArgumentException("Zielprofil enthält Verfüllung. Geometrie bitte einzeln bearbeiten.");
            if(dst.getJSONArray("pipes").length()>0){
                if(incoming.soles.size()!=1||previous.soles.size()!=1){
                    if(incoming.soles.size()!=previous.soles.size()||!incoming.transitionAngles.equals(previous.transitionAngles))throw new IllegalArgumentException("Stufenaufteilung würde die Leitungslage ändern.");
                    for(int j=0;j<previous.soles.size();j++){
                        SteppedTrenchGeometry.Sole old=previous.soles.get(j),fresh=incoming.soles.get(j);
                        if(Math.abs(old.width-fresh.width)>1e-8||Math.abs(old.depth-fresh.depth)>1e-8||Math.abs(old.bedding-fresh.bedding)>1e-8)throw new IllegalArgumentException("Sohlenmaße würden die Leitungslage ändern.");
                    }
                    // Preserve existing sole IDs and all utility coordinates. Only outward slopes change.
                    if(incoming.leftAngle>previous.leftAngle||incoming.rightAngle>previous.rightAngle)throw new IllegalArgumentException("Steilere Böschung bei belegtem Stufenprofil bitte einzeln prüfen.");
                    SteppedProfileCodec.write(dst,new SteppedTrenchGeometry(previous.soles,incoming.leftAngle,incoming.rightAngle,previous.transitionAngles));
                    continue;
                }
                SteppedTrenchGeometry.Sole old=previous.soles.get(0),fresh=incoming.soles.get(0);
                if(Math.abs(old.depth-fresh.depth)>1e-8||Math.abs(old.bedding-fresh.bedding)>1e-8)throw new IllegalArgumentException("Grabentiefe oder Bettung würde die Leitungslage ändern.");
                List<PipeLayout.Pipe> pipes=decode(dst.getJSONArray("pipes").toString());
                for(PipeLayout.Pipe pipe:pipes)if(pipe.soleId!=null&&!old.id.equals(pipe.soleId))throw new IllegalArgumentException("Unbekannte Grabensohle der Leitung.");
                List<String> warnings=PipeLayout.warnings(pipes,fresh.width,fresh.depth,0);
                if(!warnings.isEmpty())throw new IllegalArgumentException(warnings.get(0));
                incoming=new SteppedTrenchGeometry(java.util.Collections.singletonList(new SteppedTrenchGeometry.Sole(old.id,fresh.width,fresh.depth,fresh.bedding)),incoming.leftAngle,incoming.rightAngle);
            }
            SteppedProfileCodec.write(dst,incoming);
        }
        if(!prefs.edit().putString(sectionKey,next.toString()).commit())throw new IllegalStateException("Geometrieübertragung fehlgeschlagen");
    }
    synchronized void copySectionBedding(double from,double to,List<double[]> targets,String expectedSections) throws JSONException {
        JSONArray current=sections();
        if(!current.toString().equals(expectedSections))throw new IllegalStateException("Abschnitte wurden geändert. Bitte erneut öffnen.");
        JSONObject source=null;
        for(int i=0;i<current.length();i++){JSONObject row=current.getJSONObject(i);if(Math.abs(row.getDouble("from")-from)<1e-6&&Math.abs(row.getDouble("to")-to)<1e-6){source=row;break;}}
        if(source==null)throw new IllegalArgumentException("Quellprofil nicht gespeichert.");
        SteppedTrenchGeometry origin=SteppedProfileCodec.read(source);
        JSONArray next=new JSONArray(current.toString());
        for(double[] target:targets){
            JSONObject dst=null;
            for(int i=0;i<next.length();i++){JSONObject row=next.getJSONObject(i);if(Math.abs(row.getDouble("from")-target[0])<1e-6&&Math.abs(row.getDouble("to")-target[1])<1e-6){dst=row;break;}}
            if(dst==null)throw new IllegalArgumentException("Zielprofil nicht gespeichert.");
            SteppedTrenchGeometry geometry=SteppedProfileCodec.read(dst);
            if(geometry.soles.size()!=origin.soles.size())throw new IllegalArgumentException("Anzahl der Grabensohlen stimmt nicht überein.");
            if(dst.getJSONArray("pipes").length()>0||dst.has(FillSectionCodec.KEY)||dst.has(FillSectionCodec.SOLE_KEY))throw new IllegalArgumentException("Bettung bei belegtem Zielprofil bitte einzeln bearbeiten.");
            List<SteppedTrenchGeometry.Sole> rows=new java.util.ArrayList<>();
            for(int i=0;i<geometry.soles.size();i++){
                SteppedTrenchGeometry.Sole old=geometry.soles.get(i);
                rows.add(new SteppedTrenchGeometry.Sole(old.id,old.width,old.depth,origin.soles.get(i).bedding));
            }
            SteppedProfileCodec.write(dst,new SteppedTrenchGeometry(rows,geometry.leftAngle,geometry.rightAngle,geometry.transitionAngles));
        }
        if(!prefs.edit().putString(sectionKey,next.toString()).commit())throw new IllegalStateException("Bettungsübertragung fehlgeschlagen.");
    }
    /** Immutable serialized profile state for a future combined route/profile history. */
    String sectionSnapshot() throws JSONException {return sections().toString();}
    /** Compare complete profile state before restoring; never overwrite a newer edit. */
    synchronized boolean restoreSectionSnapshot(String expected,String snapshot) throws JSONException {
        if(!sectionSnapshot().equals(expected))return false;
        JSONArray rows=new JSONArray(snapshot);
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            double from=row.getDouble("from"),to=row.getDouble("to");
            if(!Double.isFinite(from)||!Double.isFinite(to)||from<0||to<=from)
                throw new IllegalArgumentException("Ungültige Stationsgrenzen");
            SteppedProfileCodec.read(row);
            decode(row.getJSONArray("pipes").toString());
            for(int j=0;j<i;j++){
                JSONObject previous=rows.getJSONObject(j);
                if(from<previous.getDouble("to")&&to>previous.getDouble("from"))
                    throw new IllegalArgumentException("Abschnittsprofile überlappen");
            }
        }
        return prefs.edit().putString(sectionKey,rows.toString()).commit();
    }
    public JSONArray sections() throws JSONException {return new JSONArray(prefs.getString(sectionKey,"[]"));}
}
