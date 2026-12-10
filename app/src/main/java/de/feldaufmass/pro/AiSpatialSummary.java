package de.feldaufmass.pro;

import java.util.EnumMap;
import java.util.Map;

/** Persistent aggregate of allowlisted Spatial AI events, independent of geometry.
 * Counts are observations, not proof of defects or causal improvement. */
final class AiSpatialSummary {
    private static final long LIMIT=1_000_000_000L;
    private final EnumMap<ArSpatialDiagnostics.Event,Long> totals=new EnumMap<>(ArSpatialDiagnostics.Event.class);
    void merge(Map<ArSpatialDiagnostics.Event,Long> delta){
        for(Map.Entry<ArSpatialDiagnostics.Event,Long> entry:delta.entrySet()){
            long n=entry.getValue();
            if(n>0)totals.put(entry.getKey(),Math.min(LIMIT,count(entry.getKey())+Math.min(n,LIMIT)));
        }
    }
    long count(ArSpatialDiagnostics.Event event){return totals.getOrDefault(event,0L);}
    String encode(){
        StringBuilder b=new StringBuilder("1");
        for(Map.Entry<ArSpatialDiagnostics.Event,Long> e:totals.entrySet())
            b.append(';').append(e.getKey().name()).append(',').append(e.getValue());
        return b.toString();
    }
    static AiSpatialSummary decode(String raw){
        AiSpatialSummary result=new AiSpatialSummary();
        if(raw==null||raw.length()>8192)return result;
        String[] parts=raw.split(";",-1);
        if(!"1".equals(parts[0])||parts.length>ArSpatialDiagnostics.Event.values().length+1)return result;
        try{
            for(int i=1;i<parts.length;i++){
                String[] row=parts[i].split(",",-1);
                if(row.length!=2)throw new IllegalArgumentException();
                ArSpatialDiagnostics.Event event=ArSpatialDiagnostics.Event.valueOf(row[0]);
                long n=Long.parseLong(row[1]);
                if(n<=0||n>LIMIT||result.totals.containsKey(event))throw new IllegalArgumentException();
                result.totals.put(event,n);
            }
            return result;
        }catch(RuntimeException invalid){return new AiSpatialSummary();}
    }
    String report(){
        StringBuilder b=new StringBuilder("Diagnostic AI · Spatial AI (gespeicherte Summen, alle Sitzungen)");
        if(totals.isEmpty())return b.append("\nNoch keine technischen Befunde.").toString();
        for(Map.Entry<ArSpatialDiagnostics.Event,Long> e:totals.entrySet())
            b.append("\n").append(e.getKey().name()).append(": ").append(e.getValue());
        b.append("\nPrüfschwerpunkte (ab 3 Beobachtungen, keine automatische Fehlerdiagnose):");
        int before=b.length();
        focus(b,ArSpatialDiagnostics.Event.WORKER_ERROR,"Worker und Ressourcen prüfen");
        focus(b,ArSpatialDiagnostics.Event.STALE_FRAME,"Suchlatenz prüfen");
        focus(b,ArSpatialDiagnostics.Event.MAP_CHANGED,"Kartenwechsel und Worker-Lebenszyklus prüfen");
        focus(b,ArSpatialDiagnostics.Event.EVIDENCE_RESET,"Geometrie und zeitliche Konsistenz prüfen");
        focus(b,ArSpatialDiagnostics.Event.NO_METRIC_POSE,"Referenzabdeckung und Bildqualität prüfen");
        focus(b,ArSpatialDiagnostics.Event.SOLVER_FEW_FEATURES,"Zu wenige aktuelle Bildmerkmale");
        focus(b,ArSpatialDiagnostics.Event.SOLVER_FEW_MATCHES,"Zu wenige Kartenübereinstimmungen");
        focus(b,ArSpatialDiagnostics.Event.SOLVER_CLUSTERED,"Räumlich zu eng verteilte Merkmale");
        focus(b,ArSpatialDiagnostics.Event.SOLVER_GEOMETRY_REJECTED,"Geometrische Solver-Ablehnung (nicht automatisch Foto-Mangel)");
        focus(b,ArSpatialDiagnostics.Event.SOLVER_INVALID_INPUT,"Ungültige Solver-Eingaben prüfen");
        focus(b,ArSpatialDiagnostics.Event.APPLICATION_REJECTED,"Registrierungsgate prüfen");
        focus(b,ArSpatialDiagnostics.Event.COVERAGE_DEFICIT_RECURRING,"Lokale Referenzabdeckung prüfen");
        focus(b,ArSpatialDiagnostics.Event.WEAK_LANDMARK_PROVENANCE,"Wenige wiederholt geometrisch bestätigte Treffer; feste Referenzen prüfen (keine Bewegungserkennung)");
        focus(b,ArSpatialDiagnostics.Event.MAP_REVALIDATION_NEEDED,"Lokal wiederholt wenige Kartentreffer trotz brauchbarer Bildbedingungen; Referenzen ergänzen (keine nachgewiesene Kartenalterung)");
        if(before==b.length())b.append(" –");
        b.append("\nWiederkehrende Entscheidungsmuster (gezählte Vorgänge, keine bewiesene physische Ursache):");
        before=b.length();
        focus(b,ArSpatialDiagnostics.Event.PATTERN_VISUAL_LIMIT,"Visuelle Zuordnung prüfen");
        focus(b,ArSpatialDiagnostics.Event.PATTERN_GEOMETRY_CONFLICT,"Geometrische Konsistenz und globale Suche prüfen");
        focus(b,ArSpatialDiagnostics.Event.PATTERN_TIMING_LIMIT,"Zeitliche Gültigkeit und Suchlatenz prüfen");
        focus(b,ArSpatialDiagnostics.Event.PATTERN_TECHNICAL_LIMIT,"Eingabedaten, Worker und Registrierung prüfen");
        if(before==b.length())b.append(" –");
        b.append("\nBildbedingungen (beobachtete Einschränkungen, keine Objekterkennung):");
        before=b.length();
        focus(b,ArSpatialDiagnostics.Event.SCENE_DARK,"Zu dunkle Bildbereiche");
        focus(b,ArSpatialDiagnostics.Event.SCENE_GLARE,"Blendung / Überbelichtung");
        focus(b,ArSpatialDiagnostics.Event.SCENE_LOW_CONTRAST,"Geringer Kontrast");
        focus(b,ArSpatialDiagnostics.Event.SCENE_BLUR_OR_SMOOTH,"Unschärfe oder strukturarme Ansicht");
        focus(b,ArSpatialDiagnostics.Event.SCENE_POOR_DISTRIBUTION,"Ungünstige Merkmalsverteilung");
        if(before==b.length())b.append(" –");
        b.append("\nVorgezogene globale Prüfungen (Beobachtungen, kein Kausalnachweis):");
        for(ArSpatialDiagnostics.Event e:new ArSpatialDiagnostics.Event[]{ArSpatialDiagnostics.Event.EXTRA_GLOBAL_MISS,
                ArSpatialDiagnostics.Event.EXTRA_GLOBAL_CANDIDATE,ArSpatialDiagnostics.Event.EXTRA_GLOBAL_APPLIED,
                ArSpatialDiagnostics.Event.EXTRA_GLOBAL_COOLDOWN})
            b.append("\n").append(e.name()).append(": ").append(count(e));
        b.append("\nDirekt beobachtete Zusammenhänge (gleicher Verarbeitungsvorgang):");
        before=b.length();
        focus(b,ArSpatialDiagnostics.Event.RESET_MISSING_POSE,"Fehlende metrische Pose → Bestätigungsserie unterbrochen");
        focus(b,ArSpatialDiagnostics.Event.RESET_EXPIRED,"Zeitlimit → Bestätigungsserie unterbrochen");
        focus(b,ArSpatialDiagnostics.Event.RESET_GEOMETRY,"Geometrische Abweichung → Bestätigungsserie unterbrochen");
        focus(b,ArSpatialDiagnostics.Event.RESET_ROTATION,"Rotationsabweichung → Bestätigungsserie unterbrochen");
        focus(b,ArSpatialDiagnostics.Event.RESET_INVALID_INPUT,"Ungültige Eingabedaten → Bestätigungsserie unterbrochen");
        focus(b,ArSpatialDiagnostics.Event.BRIDGE_LOST_STALE_FRAME,"Veraltetes Bild → Foto-Zwischenserie verloren");
        focus(b,ArSpatialDiagnostics.Event.BRIDGE_LOST_MAP_CHANGE,"Kartenwechsel → Foto-Zwischenserie verloren");
        focus(b,ArSpatialDiagnostics.Event.BRIDGE_LOST_WORKER_ERROR,"Worker-Fehler → Foto-Zwischenserie verloren");
        focus(b,ArSpatialDiagnostics.Event.BRIDGE_LOST_GEOMETRIC_SEQUENCE,"Bestätigungsserie unterbrochen → Foto-Zwischenserie verloren");
        if(before==b.length())b.append(" –");
        return b.append("\nSchutzablehnungen sind nicht automatisch Programmfehler. Keine Änderung von Messdaten oder Grenzwerten.").toString();
    }
    private void focus(StringBuilder b,ArSpatialDiagnostics.Event event,String label){
        if(count(event)>=3)b.append("\n• ").append(label).append(" (").append(count(event)).append(")");
    }
}
