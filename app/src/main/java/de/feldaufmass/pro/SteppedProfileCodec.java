package de.feldaufmass.pro;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.List;

/** Shared serialization for section profiles, templates and quantity calculations. */
final class SteppedProfileCodec {
    static final String KEY="soles";
    private SteppedProfileCodec(){}
    static SteppedTrenchGeometry read(JSONObject row) throws JSONException {
        double angle=PipeLayoutStore.slope(row,90);
        List<SteppedTrenchGeometry.Sole> soles=new ArrayList<>();
        if(row.has(KEY)){
            JSONArray items=row.getJSONArray(KEY);
            for(int i=0;i<items.length();i++){
                JSONObject item=items.getJSONObject(i);
                soles.add(new SteppedTrenchGeometry.Sole(item.optString("id","legacy-sole-"+i),item.getDouble("width"),item.getDouble("depth"),item.optDouble("bedding",0)));
            }
        }else{
            soles.add(new SteppedTrenchGeometry.Sole("legacy-sole-0",row.getDouble("width"),row.getDouble("depth"),0));
        }
        List<Double> transitions=new ArrayList<>();
        JSONArray saved=row.optJSONArray("transitionAngles");
        for(int i=0;i<soles.size()-1;i++)transitions.add(saved==null?90.0:saved.optDouble(i,90.0));
        return new SteppedTrenchGeometry(soles,row.optDouble("leftSlopeAngle",angle),row.optDouble("rightSlopeAngle",angle),transitions);
    }
    static JSONObject write(JSONObject row,SteppedTrenchGeometry geometry) throws JSONException {
        JSONArray items=new JSONArray();
        for(SteppedTrenchGeometry.Sole sole:geometry.soles){
            items.put(new JSONObject().put("id",sole.id).put("width",sole.width).put("depth",sole.depth).put("bedding",sole.bedding));
        }
        JSONArray transitions=new JSONArray();for(double angle:geometry.transitionAngles)transitions.put(angle);
        return row.put(KEY,items).put("transitionAngles",transitions)
            .put("width",geometry.bottomWidth()).put("depth",geometry.maxDepth())
            .put("slopeAngle",geometry.leftAngle)
            .put("leftSlopeAngle",geometry.leftAngle).put("rightSlopeAngle",geometry.rightAngle);
    }
}
