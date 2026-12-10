package de.feldaufmass.pro;

import com.google.ar.core.Pose;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

/** Historical visual evidence, not a current registration or approval to merge.
 * Transform direction is provisional project -> original project. */
final class ArMapRelationRecord {
    final String scope,draftHash,baselineHash;
    final Pose provisionalToOriginal;
    final double spreadMetres,displacementMetres;
    final long observedAt;
    final ArReconciliationPolicy.Decision decision;
    ArMapRelationRecord(String scope,String draftHash,String baselineHash,Pose transform,
            double spread,double displacement,long observedAt,ArReconciliationPolicy.Decision decision){
        if(!ArReferenceMapScope.provisional(scope)||!validHash(draftHash)||!validHash(baselineHash)
                ||transform==null||!Double.isFinite(spread)||spread<0||!Double.isFinite(displacement)
                ||displacement<0||observedAt<=0||decision==null)throw new IllegalArgumentException("Ungültige Kartenbeziehung");
        ArReferenceMapScope.key("validation",scope);
        double norm=0;
        for(float v:transform.getTranslation())if(!Float.isFinite(v))throw new IllegalArgumentException("Ungültige Position");
        for(float v:transform.getRotationQuaternion()){
            if(!Float.isFinite(v))throw new IllegalArgumentException("Ungültige Rotation");
            norm+=(double)v*v;
        }
        if(Math.abs(norm-1)>.01)throw new IllegalArgumentException("Ungültige Rotation");
        this.scope=scope;this.draftHash=draftHash;this.baselineHash=baselineHash;
        this.provisionalToOriginal=new Pose(transform.getTranslation().clone(),transform.getRotationQuaternion().clone());
        spreadMetres=spread;displacementMetres=displacement;this.observedAt=observedAt;this.decision=decision;
    }
    private static boolean validHash(String s){return s!=null&&s.matches("[0-9a-f]{64}");}
    static String fingerprint(String s){
        if(s==null)return null;
        try{
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder(64);
            for(byte b:digest)hex.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
            return hex.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    boolean matches(String activeScope,String draft,String baseline){
        return scope.equals(activeScope)&&draftHash.equals(fingerprint(draft))&&baselineHash.equals(fingerprint(baseline));
    }
    private static JSONArray array(float[] values) throws JSONException{
        JSONArray a=new JSONArray();for(float v:values)a.put((double)v);return a;
    }
    private static float[] values(JSONArray a,int n) throws JSONException{
        if(a.length()!=n)throw new JSONException("Ungültige Pose");
        float[] v=new float[n];
        for(int i=0;i<n;i++){v[i]=(float)a.getDouble(i);if(!Float.isFinite(v[i]))throw new JSONException("Ungültige Pose");}
        return v;
    }
    JSONObject json() throws JSONException{
        return new JSONObject().put("version",1).put("scope",scope).put("draftHash",draftHash)
            .put("baselineHash",baselineHash).put("translation",array(provisionalToOriginal.getTranslation()))
            .put("rotation",array(provisionalToOriginal.getRotationQuaternion())).put("spread",spreadMetres)
            .put("displacement",displacementMetres).put("time",observedAt).put("decision",decision.name());
    }
    static ArMapRelationRecord read(JSONObject j) throws JSONException{
        if(j.getInt("version")!=1)throw new JSONException("Unbekannte Kartenbeziehung");
        return new ArMapRelationRecord(j.getString("scope"),j.getString("draftHash"),j.getString("baselineHash"),
            new Pose(values(j.getJSONArray("translation"),3),values(j.getJSONArray("rotation"),4)),
            j.getDouble("spread"),j.getDouble("displacement"),j.getLong("time"),
            ArReconciliationPolicy.Decision.valueOf(j.getString("decision")));
    }
}
