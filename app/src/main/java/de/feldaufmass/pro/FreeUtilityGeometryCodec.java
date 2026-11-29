package de.feldaufmass.pro;

import org.json.*;
import java.util.*;

final class FreeUtilityGeometryCodec {
 private FreeUtilityGeometryCodec(){}
 static JSONObject encode(FreeUtilityGeometry geometry)throws JSONException{
  JSONArray points=new JSONArray(),lengths=new JSONArray();
  for(FreeUtilityGeometry.Point p:geometry.points)points.put(new JSONArray().put(p.x).put(p.y));
  for(double m:geometry.metres)lengths.put(Double.isNaN(m)?JSONObject.NULL:m);
  return new JSONObject().put("points",points).put("metres",lengths);
 }
 static FreeUtilityGeometry decode(JSONObject data)throws JSONException{
  JSONArray pp=data.getJSONArray("points"),mm=data.getJSONArray("metres");
  List<FreeUtilityGeometry.Point> points=new ArrayList<>();
  List<Double> metres=new ArrayList<>();
  for(int i=0;i<pp.length();i++){JSONArray p=pp.getJSONArray(i);points.add(new FreeUtilityGeometry.Point(p.getDouble(0),p.getDouble(1)));}
  for(int i=0;i<mm.length();i++)metres.add(mm.isNull(i)?Double.NaN:mm.getDouble(i));
  return new FreeUtilityGeometry(points,metres);
 }
}
