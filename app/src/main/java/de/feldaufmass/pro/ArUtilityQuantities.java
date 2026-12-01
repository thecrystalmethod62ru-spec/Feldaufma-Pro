package de.feldaufmass.pro;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Read-only preliminary quantities; intentionally never added to approved project quantities. */
final class ArUtilityQuantities {
    private ArUtilityQuantities(){}
    static String report(ArMeasure measure){
        if(measure==null||measure.utilities().isEmpty())return "";
        Map<String,Double> lengths=new LinkedHashMap<>();
        Map<String,Integer> counts=new LinkedHashMap<>();
        int incomplete=0;
        for(ArMeasure.UtilityLine line:measure.utilities()){
            double length=line.spatialLength(measure.scale());
            if(line.vertices.size()<2||!Double.isFinite(length)||length<=0){incomplete++;continue;}
            String key=line.kind+" · "+line.name;
            lengths.put(key,lengths.getOrDefault(key,0.0)+length);
        }
        for(ArMeasure.UtilityFitting f:measure.fittings()){
            String key=f.label+" · "+f.quality.name();
            counts.put(key,counts.getOrDefault(key,0)+1);
        }
        StringBuilder text=new StringBuilder("\n\nAR-Leitungsmengen – vorläufig, nicht addiert");
        for(Map.Entry<String,Double> row:lengths.entrySet())text.append(String.format(Locale.GERMANY,"\n%s: %.2f m",row.getKey(),row.getValue()));
        for(Map.Entry<String,Integer> row:counts.entrySet())text.append("\n").append(row.getKey()).append(": ").append(row.getValue()).append(" Stk.");
        if(incomplete>0)text.append("\nLeitungen ohne vollständiges Maß: ").append(incomplete);
        text.append("\n3D-Längen entlang erfasster Oberfläche. Keine bestätigten Achsmaße. Vor Übernahme Dubletten und Lage prüfen.");
        return text.toString();
    }
}
