package de.feldaufmass.pro;

import java.util.Arrays;
import java.util.Locale;

/** Bounded, session-only timing telemetry. No imagery, coordinates or project IDs. */
final class LocalReferencePerformance {
    enum Stage { SEARCH, CAPTURE, SURFACE, CHECKPOINT, QUALITY, RESTORE }
    private static final int WINDOW=128;
    private static final class Series {
        final long[] values=new long[WINDOW];
        long count,failures,max;
        int size,next;
        void add(long ms,boolean ok){
            if(ms<0)return;
            count++;if(!ok)failures++;
            max=Math.max(max,ms);values[next]=ms;next=(next+1)%WINDOW;
            size=Math.min(WINDOW,size+1);
        }
        String report(){
            if(size==0)return "–";
            long[] sorted=Arrays.copyOf(values,size);Arrays.sort(sorted);
            double sum=0;for(long ms:sorted)sum+=ms;
            return String.format(Locale.GERMANY,
                "%d Versuche, %d ohne Erfolg · Ø %.0f ms · P95 %d ms · Max %d ms",
                count,failures,sum/size,sorted[(int)Math.ceil(size*0.95)-1],max);
        }
    }
    final ArSpatialDiagnostics spatial=new ArSpatialDiagnostics();
    private final Series[] stages=new Series[Stage.values().length];
    private double fps=Double.NaN,minFps=Double.POSITIVE_INFINITY;
    private long javaUsed=-1,javaLimit=-1,nativeUsed=-1,peakJava=-1,peakNative=-1;
    private int thermal=-1,landmarks=-1;
    private boolean saver;
    private final java.util.ArrayDeque<String> searchComparisons=new java.util.ArrayDeque<>();
    private long searchComparisonCount;
    private final java.util.EnumMap<ArNeuralSearchPolicy.Decision,Long> neuralShadowDecisions=
        new java.util.EnumMap<>(ArNeuralSearchPolicy.Decision.class);
    // Counterfactual telemetry only: assume future model/map availability.
    // Java heap headroom is a provisional proxy, not a native memory budget.
    // No model inference, file access or position change follows a decision.
    synchronized void neuralShadowDecision(ArNeuralSearchPolicy policy,long frame,long now,
            ArRecoveryStrategy.Cause cause,boolean candidate,boolean global,boolean usableImage){
        boolean headroom=javaUsed>=0&&javaLimit>=javaUsed&&javaLimit-javaUsed>=64L*1024*1024;
        ArNeuralSearchPolicy.Decision decision=policy.afterOrb(frame,now,cause,candidate,global,
            usableImage,true,true,true,thermal,saver,headroom);
        neuralShadowDecisions.put(decision,neuralShadowDecisions.getOrDefault(decision,0L)+1L);
    }
    private long photoCandidates,photoGeometricMatches,photoBridgesAccepted,photoBridgesRejected;
    private final java.util.EnumMap<LocalReferencePhotoIndex.Status,Long> photoSearchResults=new java.util.EnumMap<>(LocalReferencePhotoIndex.Status.class);
    private final Series photoSearchTime=new Series();
    synchronized void photoSearch(LocalReferencePhotoIndex.Status status,long ms){
        if(status==LocalReferencePhotoIndex.Status.CANCELLED)return;
        photoSearchResults.put(status,photoSearchResults.getOrDefault(status,0L)+1);
        photoSearchTime.add(ms,status==LocalReferencePhotoIndex.Status.MATCH);
    }
    synchronized void photoBridge(boolean accepted){
        if(accepted)photoBridgesAccepted++;else photoBridgesRejected++;
        spatial.bridge(accepted);
    }
    private String lastPhotoShadow="";
    synchronized void photoShadow(int distance,int inliers,int stable,long ms){
        photoCandidates++;if(inliers>0)photoGeometricMatches++;
        lastPhotoShadow="Bilddistanz "+distance+"/128 · Inlier "+inliers+" · stabil "+stable+" · "+ms+" ms";
    }
    enum RecoveryPath { LOCAL, EXPANDED, GLOBAL, PHOTO }
    private final Series[] recoveryPaths=new Series[RecoveryPath.values().length];
    synchronized void recoveryAttempt(RecoveryPath path,long ms,boolean candidate){
        recoveryPaths[path.ordinal()].add(ms,candidate);
    }
    private final java.util.LinkedHashMap<String,Long> recoveryStrategies=new java.util.LinkedHashMap<>();
    synchronized void recoveryStrategy(ArRecoveryStrategy.Cause cause,String action){
        String key=cause.name()+" → "+action;
        recoveryStrategies.put(key,recoveryStrategies.getOrDefault(key,0L)+1);
    }
    private final java.util.LinkedHashMap<String,Long> searchFailures=new java.util.LinkedHashMap<>();
    private String lastSearchFailure="";
    synchronized void searchFailure(String reason,int features,int matches){
        if(reason==null)reason="Unbekannt";
        String category=reason.startsWith("ORB Treffer")?"Zu wenige ORB-Treffer":
            reason.startsWith("RANSAC")?"Zu wenige RANSAC-Inlier":
            reason.startsWith("Projektionsfehler")?"Projektionsfehler":
            reason.startsWith("Merkmale zu eng")?"Merkmale zu eng verteilt":
            reason.startsWith("PnP")?"PnP fehlgeschlagen":"Sonstige";
        searchFailures.put(category,searchFailures.getOrDefault(category,0L)+1);
        lastSearchFailure=reason+" · ORB "+features+" · Treffer "+matches;
    }
    synchronized void searchComparison(int mapRows,long globalNs,long directNs,
            int globalInliers,int directInliers,double globalRms,double directRms,double cameraCm,double rotationDeg){
        if(searchComparisons.size()>=12)searchComparisons.removeFirst();
        searchComparisons.addLast(String.format(Locale.GERMANY,
            "#%d · Karte %d · Global %.2f ms (%d Inlier / %.2f px) · Direkt %.2f ms (%d Inlier / %.2f px) · Pose Δ %.2f cm / %.3f°",
            ++searchComparisonCount,mapRows,globalNs/1e6,globalInliers,globalRms,directNs/1e6,directInliers,directRms,cameraCm,rotationDeg));
    }
    private final java.util.ArrayDeque<String> checkpointDetails=new java.util.ArrayDeque<>();
    private long checkpointDetailCount;
    private int pendingViews=-1,pendingLandmarks=-1;
    synchronized void checkpointDetail(String detail,int views,int points){
        if(detail==null||detail.isEmpty())return;
        if(checkpointDetails.size()>=24)checkpointDetails.removeFirst();
        checkpointDetails.addLast("#"+(++checkpointDetailCount)+" "+detail);
        pendingViews=views;pendingLandmarks=points;
    }
    LocalReferencePerformance(){
        for(int i=0;i<stages.length;i++)stages[i]=new Series();
        for(int i=0;i<recoveryPaths.length;i++)recoveryPaths[i]=new Series();
    }
    synchronized void record(Stage stage,long ms,boolean ok){stages[stage.ordinal()].add(ms,ok);}
    synchronized void render(double value){
        if(!Double.isFinite(value)||value<0)return;
        fps=value;minFps=Math.min(minFps,value);
    }
    synchronized void memory(long javaBytes,long limitBytes,long nativeBytes){
        javaUsed=javaBytes;javaLimit=limitBytes;nativeUsed=nativeBytes;
        peakJava=Math.max(peakJava,javaBytes);peakNative=Math.max(peakNative,nativeBytes);
    }
    synchronized void power(int severity,boolean saving){thermal=severity;saver=saving;}
    synchronized void landmarks(int count){if(count>=0)landmarks=count;}
    private static String mib(long bytes){
        return bytes<0?"–":String.format(Locale.GERMANY,"%.1f MiB",bytes/1048576.0);
    }
    synchronized String report(){
        StringBuilder s=new StringBuilder("OpenCV · Sitzungsdiagnose\n");
        s.append("FPS: ").append(Double.isFinite(fps)?String.format(Locale.GERMANY,"%.1f · Min %.1f",fps,minFps):"–");
        s.append("\nJava-Heap: ").append(mib(javaUsed)).append(" / ").append(mib(javaLimit));
        s.append(" · Spitze ").append(mib(peakJava));
        s.append("\nNative Heap: ").append(mib(nativeUsed)).append(" · Spitze ").append(mib(peakNative));
        s.append("\nThermalstatus Android (0–6): ").append(thermal<0?"unbekannt":Integer.toString(thermal));
        s.append("\nEnergiesparmodus: ").append(saver?"an":"aus");
        s.append("\nGespeicherte Merkmale: ").append(landmarks<0?"–":Integer.toString(landmarks));
        String[] labels={"Positionssuche","Merkmalerfassung (Worker)","Oberflächen-Fallback (AR)","Referenz-Checkpoint","Qualitätsprüfung","Bestätigte Wiederherstellung (Gesamtdauer)"};
        for(Stage stage:Stage.values())s.append("\n\n").append(labels[stage.ordinal()]).append(": ").append(stages[stage.ordinal()].report());
        s.append("\n\nPositionssuche · Ablehnungsgründe: ");
        if(searchFailures.isEmpty())s.append("–");
        else{
            for(java.util.Map.Entry<String,Long> entry:searchFailures.entrySet())s.append("\n").append(entry.getKey()).append(": ").append(entry.getValue());
            s.append("\nLetzter Befund: ").append(lastSearchFailure);
        }
        s.append("\n\nSpatial AI · Suchstrategie:");
        if(recoveryStrategies.isEmpty())s.append(" –");
        else for(java.util.Map.Entry<String,Long> entry:recoveryStrategies.entrySet())
            s.append("\n").append(entry.getKey()).append(": ").append(entry.getValue());
        s.append("\n\nSpatial AI · DISK/LightGlue Plansimulation (kein Modell geladen, keine Inferenz):");
        if(neuralShadowDecisions.isEmpty())s.append(" –");
        else{
            s.append("\nAnnahme: kompatible Karte und Modell verfügbar; Java-Heap-Puffer nur Näherung.");
            for(java.util.Map.Entry<ArNeuralSearchPolicy.Decision,Long> entry:neuralShadowDecisions.entrySet())
                s.append("\n").append(entry.getKey().name()).append(": ").append(entry.getValue());
        }
        s.append("\n\nSpatial AI · ausgeführte Suchwege (Kandidaten, keine bestätigten Positionen):");
        String[] pathLabels={"Lokal","Erweitert lokal","Global","Foto-Zwischenprüfung"};
        for(RecoveryPath path:RecoveryPath.values())
            s.append("\n").append(pathLabels[path.ordinal()]).append(": ").append(recoveryPaths[path.ordinal()].report());
        s.append("\n\nOpenCV · A/B-Suche (identisches Kamerabild, Direkt nur Vergleich, keine Positionsänderung):");
        if(searchComparisons.isEmpty())s.append(" –");
        else for(String comparison:searchComparisons)s.append("\n").append(comparison);
        s.append("\n\nFoto-Referenz · Suche: ").append(photoSearchTime.report());
        for(java.util.Map.Entry<LocalReferencePhotoIndex.Status,Long> entry:photoSearchResults.entrySet())
            s.append("\n").append(entry.getKey().name()).append(": ").append(entry.getValue());
        s.append("\nFoto-Referenz · Zwischenprüfung: ").append(photoBridgesAccepted).append(" erhalten / ")
                .append(photoBridgesRejected).append(" verworfen (keine Positionsstimme)");
        s.append("\nFoto-Referenz · Geometrieprüfung (keine Positionsänderung): ")
                .append(photoCandidates).append(" Kandidaten · ").append(photoGeometricMatches).append(" geometrische Treffer");
        if(!lastPhotoShadow.isEmpty())s.append("\nLetzter Befund: ").append(lastPhotoShadow);
        s.append("\n\n").append(spatial.report());
        s.append("\n\nReferenz-Checkpoint · Details (letzte bis zu 24):");
        if(checkpointDetails.isEmpty())s.append(" –");
        else{
            s.append("\nPuffer beim letzten Checkpoint: ").append(pendingViews)
                    .append(" Ansichten / ").append(pendingLandmarks).append(" Merkmale");
            for(String detail:checkpointDetails)s.append("\n\n").append(detail);
        }
        s.append("\n\nØ/P95: letzte bis zu 128 Messungen je Vorgang. Max/Anzahl: gesamte Sitzung. Heap-Werte sind keine Gesamtprozess-RAM-Messung. Keine GPS-, Bild- oder Projektdaten.");
        return s.toString();
    }
}
