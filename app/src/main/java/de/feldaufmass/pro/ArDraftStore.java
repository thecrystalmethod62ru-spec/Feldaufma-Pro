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
    boolean clear(){return preferences.edit().remove(KEY).commit();}
}
