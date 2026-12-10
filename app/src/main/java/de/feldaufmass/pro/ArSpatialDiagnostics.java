package de.feldaufmass.pro;

import java.util.ArrayDeque;
import java.util.EnumMap;

/** Bounded technical observations; no coordinates, images or user data.
 * A rejection is protective behavior, not necessarily a software defect. */
final class ArSpatialDiagnostics {
    enum Event {
        NO_METRIC_POSE, EVIDENCE_RESET, STALE_FRAME, MAP_CHANGED, WORKER_ERROR,
        APPLICATION_REJECTED, RESTORED, PHOTO_BRIDGE_ACCEPTED, PHOTO_BRIDGE_REJECTED,
        RESTORED_AFTER_BRIDGE, BRIDGE_SEQUENCE_LOST, COVERAGE_DEFICIT_RECURRING,
        RESET_MISSING_POSE, RESET_EXPIRED, RESET_INVALID_INPUT, RESET_ROTATION, RESET_GEOMETRY,
        BRIDGE_LOST_STALE_FRAME, BRIDGE_LOST_MAP_CHANGE, BRIDGE_LOST_WORKER_ERROR, BRIDGE_LOST_GEOMETRIC_SEQUENCE,
        SOLVER_FEW_FEATURES, SOLVER_FEW_MATCHES, SOLVER_CLUSTERED, SOLVER_GEOMETRY_REJECTED, SOLVER_INVALID_INPUT,
        PATTERN_VISUAL_LIMIT, PATTERN_GEOMETRY_CONFLICT, PATTERN_TIMING_LIMIT, PATTERN_TECHNICAL_LIMIT,
        EXTRA_GLOBAL_MISS, EXTRA_GLOBAL_CANDIDATE, EXTRA_GLOBAL_APPLIED, EXTRA_GLOBAL_COOLDOWN,
        SCENE_DARK, SCENE_GLARE, SCENE_LOW_CONTRAST, SCENE_BLUR_OR_SMOOTH, SCENE_POOR_DISTRIBUTION,
        WEAK_LANDMARK_PROVENANCE, MAP_REVALIDATION_NEEDED
    }
    private static final int WINDOW=128;
    private final ArrayDeque<Event> recent=new ArrayDeque<>(WINDOW);
    private final EnumMap<Event,Long> totals=new EnumMap<>(Event.class);
    private boolean bridged;
    // Advice has its own recovery-local window. Historical diagnostic totals
    // must not steer a new search or change any registration gate.
    private final ArrayDeque<Event> adviceEvents=new ArrayDeque<>(WINDOW);
    private final EnumMap<Event,Integer> adviceCounts=new EnumMap<>(Event.class);
    enum Advice {
        NONE(""),
        FIXED_FEATURES("Feste, strukturierte Umgebung aus einem anderen Blickwinkel suchen"),
        STABLE_VIEW("Kamera langsam bewegen und feste Referenzen erneut anvisieren"),
        FRESH_FRAME("Kamera kurz ruhig halten, bis die Bildprüfung abgeschlossen ist"),
        MAP_WAIT("Aktuelle Referenzkarte erneut prüfen lassen"),
        TECHNICAL("Automatische Prüfung wiederholen; bei anhaltendem Problem manuell ausrichten");
        final String hint;
        Advice(String hint){this.hint=hint;}
    }
    // Each pattern counts a distinct decision, never the number of log
    // events produced by that decision. Mixed symptoms remain observations.
    private ArRecoveryStrategy.Cause pendingSolver=ArRecoveryStrategy.Cause.UNKNOWN;
    final ArMapRevalidationEvidence mapRevalidation=new ArMapRevalidationEvidence();
    private int extraGlobalMisses,extraGlobalCooldown;
    private int scenePressure;
    private long sceneObservedAt=-1;
    // Classify only observed image limitations, not semantic objects or
    // weather. A usable metric candidate is stronger than an image hint.
    synchronized void observeScene(long now,String hint,boolean metricCandidate,boolean clustered){
        if(now<0)return;
        if(sceneObservedAt<0||now<sceneObservedAt||now-sceneObservedAt>10000)scenePressure=0;
        sceneObservedAt=now;
        Event event=null;
        if(!metricCandidate){
            if("Mehr Licht oder hellere Struktur anvisieren".equals(hint))event=Event.SCENE_DARK;
            else if("Blendung vermeiden – Blickwinkel ändern".equals(hint))event=Event.SCENE_GLARE;
            else if("Kontrastreiche, feste Struktur anvisieren".equals(hint))event=Event.SCENE_LOW_CONTRAST;
            else if("Kamera ruhig halten – Bild wirkt unscharf oder strukturarm".equals(hint))event=Event.SCENE_BLUR_OR_SMOOTH;
            else if(clustered)event=Event.SCENE_POOR_DISTRIBUTION;
        }
        if(event!=null){record(event);scenePressure=Math.min(6,scenePressure+1);}
        else scenePressure=Math.max(0,scenePressure-1);
    }
    // A weakly supported inlier set is not proof of moving objects.
    // Keep all global descriptor competitors; only advise search scheduling.
    synchronized void observeLandmarkProvenance(int inliers,int stableInliers,boolean photoAdvisory){
        if(photoAdvisory||inliers<12||stableInliers<0||stableInliers>inliers)return;
        if(stableInliers<8||2L*stableInliers<inliers)record(Event.WEAK_LANDMARK_PROVENANCE);
    }
    synchronized boolean allowSceneAcceleration(long now){
        return sceneObservedAt<0||now<sceneObservedAt||now-sceneObservedAt>10000||scenePressure<3;
    }
    synchronized void startRecoveryAdvice(){adviceEvents.clear();adviceCounts.clear();pendingSolver=ArRecoveryStrategy.Cause.UNKNOWN;
        extraGlobalMisses=extraGlobalCooldown=0;scenePressure=0;sceneObservedAt=-1;mapRevalidation.clear();}
    // Count only completed, current observations of a genuinely advanced
    // global search. A visually applied pose is not causal proof or truth.
    synchronized void adaptiveGlobalOutcome(boolean advanced,boolean candidate,boolean applied){
        if(!advanced){
            if(extraGlobalCooldown>0)extraGlobalCooldown--;
            return;
        }
        if(applied){record(Event.EXTRA_GLOBAL_APPLIED);extraGlobalMisses=0;return;}
        if(candidate){record(Event.EXTRA_GLOBAL_CANDIDATE);extraGlobalMisses=0;return;}
        record(Event.EXTRA_GLOBAL_MISS);
        if(++extraGlobalMisses>=3){
            extraGlobalMisses=0;extraGlobalCooldown=4;record(Event.EXTRA_GLOBAL_COOLDOWN);
        }
    }
    private void classifyMetricDecision(boolean candidate,LocalReferenceStability.ResetCause cause,boolean verified,boolean applied){
        ArRecoveryStrategy.Cause solver=pendingSolver;
        pendingSolver=ArRecoveryStrategy.Cause.UNKNOWN;
        if(applied)return;
        if(cause==LocalReferenceStability.ResetCause.INVALID_INPUT||solver==ArRecoveryStrategy.Cause.INVALID_INPUT
                ||(verified&&!applied)){record(Event.PATTERN_TECHNICAL_LIMIT);return;}
        if(cause==LocalReferenceStability.ResetCause.EXPIRED){record(Event.PATTERN_TIMING_LIMIT);return;}
        if(cause==LocalReferenceStability.ResetCause.ROTATION||cause==LocalReferenceStability.ResetCause.GEOMETRY
                ||solver==ArRecoveryStrategy.Cause.GEOMETRY_REJECTED){record(Event.PATTERN_GEOMETRY_CONFLICT);return;}
        if(!candidate&&(solver==ArRecoveryStrategy.Cause.TOO_FEW_FEATURES
                ||solver==ArRecoveryStrategy.Cause.TOO_FEW_MATCHES||solver==ArRecoveryStrategy.Cause.CLUSTERED))
            record(Event.PATTERN_VISUAL_LIMIT);
    }
    synchronized void solverFailure(ArRecoveryStrategy.Cause cause){
        if(cause==null)return;
        pendingSolver=cause;
        switch(cause){
            case TOO_FEW_FEATURES:record(Event.SOLVER_FEW_FEATURES);break;
            case TOO_FEW_MATCHES:record(Event.SOLVER_FEW_MATCHES);break;
            case CLUSTERED:record(Event.SOLVER_CLUSTERED);break;
            case GEOMETRY_REJECTED:record(Event.SOLVER_GEOMETRY_REJECTED);break;
            case INVALID_INPUT:record(Event.SOLVER_INVALID_INPUT);break;
            default:break;
        }
    }
    private int countAdvice(Event e){return adviceCounts.getOrDefault(e,0);}
    synchronized Advice recoveryAdvice(){
        Event[] events={Event.WORKER_ERROR,Event.RESET_INVALID_INPUT,Event.APPLICATION_REJECTED,
                Event.MAP_CHANGED,Event.STALE_FRAME,Event.RESET_EXPIRED,
                Event.RESET_GEOMETRY,Event.RESET_ROTATION,Event.NO_METRIC_POSE};
        Advice[] hints={Advice.TECHNICAL,Advice.TECHNICAL,Advice.TECHNICAL,
                Advice.MAP_WAIT,Advice.FRESH_FRAME,Advice.FRESH_FRAME,
                Advice.STABLE_VIEW,Advice.STABLE_VIEW,Advice.FIXED_FEATURES};
        int best=2;Advice selected=Advice.NONE;
        for(int i=0;i<events.length;i++){
            int n=adviceCounts.getOrDefault(events[i],0);
            if(n>best){best=n;selected=hints[i];}
        }
        // More specific observations take precedence over a generic miss.
        if(countAdvice(Event.SOLVER_INVALID_INPUT)>=3)return Advice.TECHNICAL;
        if(countAdvice(Event.SOLVER_GEOMETRY_REJECTED)>=3&&selected==Advice.FIXED_FEATURES)return Advice.STABLE_VIEW;
        if(selected==Advice.NONE&&(countAdvice(Event.SOLVER_CLUSTERED)>=3
                ||countAdvice(Event.SOLVER_FEW_FEATURES)>=3||countAdvice(Event.SOLVER_FEW_MATCHES)>=3))return Advice.FIXED_FEATURES;
        return selected;
    }
    // The local solver can repeatedly disagree with the metric sequence.
    // Ask for global verification sooner, never relax the evidence gate or
    // increase the interval selected by the existing learning history.
    synchronized int recoveryGlobalInterval(int learnedInterval,boolean resourcesPermit){
        int safe=Math.max(2,Math.min(ArLearningHistory.DEFAULT_GLOBAL_INTERVAL,learnedInterval));
        if(!resourcesPermit||extraGlobalCooldown>0)return safe;
        if(countAdvice(Event.PATTERN_TECHNICAL_LIMIT)>=3||countAdvice(Event.PATTERN_TIMING_LIMIT)>=3)return safe;
        int conflicts=adviceCounts.getOrDefault(Event.RESET_GEOMETRY,0)
                +adviceCounts.getOrDefault(Event.RESET_ROTATION,0);
        if((conflicts>=3||countAdvice(Event.PATTERN_GEOMETRY_CONFLICT)>=3
                ||countAdvice(Event.WEAK_LANDMARK_PROVENANCE)>=3)&&adviceCounts.getOrDefault(Event.STALE_FRAME,0)<3
                &&adviceCounts.getOrDefault(Event.WORKER_ERROR,0)<3
                &&adviceCounts.getOrDefault(Event.RESET_EXPIRED,0)<3)
            return Math.min(safe,2);
        return safe;
    }
    // A hard visual search may justify collecting more photos AFTER a
    // confirmed pose. Slow hardware and map changes are not photo deficits.
    synchronized boolean recoveryPhotoPriority(long elapsedMs){
        if(elapsedMs<15000)return false;
        int misses=adviceCounts.getOrDefault(Event.NO_METRIC_POSE,0);
        int photoMisses=adviceCounts.getOrDefault(Event.PHOTO_BRIDGE_REJECTED,0);
        // A series of poor camera views is not evidence that the map
        // lacks photographs. Only reinforce after useful metric recovery.
        int sceneLimit=countAdvice(Event.SCENE_DARK)+countAdvice(Event.SCENE_GLARE)
                +countAdvice(Event.SCENE_LOW_CONTRAST)+countAdvice(Event.SCENE_BLUR_OR_SMOOTH);
        return (misses>=3||photoMisses>=3)
                &&(sceneLimit<3||countAdvice(Event.SOLVER_FEW_MATCHES)>sceneLimit)
                &&countAdvice(Event.PATTERN_TECHNICAL_LIMIT)<3
                &&countAdvice(Event.PATTERN_TIMING_LIMIT)<3
                &&countAdvice(Event.PATTERN_GEOMETRY_CONFLICT)<3
                &&countAdvice(Event.SOLVER_GEOMETRY_REJECTED)<3
                &&countAdvice(Event.SOLVER_INVALID_INPUT)<3
                &&adviceCounts.getOrDefault(Event.WORKER_ERROR,0)<3
                &&adviceCounts.getOrDefault(Event.STALE_FRAME,0)<3
                &&adviceCounts.getOrDefault(Event.MAP_CHANGED,0)<3;
    }
    private void trackAdvice(Event event){
        if(event==Event.RESTORED){startRecoveryAdvice();return;}
        if(adviceEvents.size()==WINDOW){
            Event old=adviceEvents.removeFirst();
            int n=adviceCounts.get(old);
            if(n==1)adviceCounts.remove(old);else adviceCounts.put(old,n-1);
        }
        adviceEvents.addLast(event);
        adviceCounts.put(event,adviceCounts.getOrDefault(event,0)+1);
    }
    private final EnumMap<Event,Long> pending=new EnumMap<>(Event.class);
    private long diagnosticGeneration=-1;
    synchronized void syncGeneration(long generation){
        if(diagnosticGeneration!=generation){pending.clear();bridged=false;startRecoveryAdvice();diagnosticGeneration=generation;}
    }
    synchronized EnumMap<Event,Long> drain(long generation){
        syncGeneration(generation);
        EnumMap<Event,Long> result=new EnumMap<>(pending);pending.clear();return result;
    }
    synchronized void record(Event event){
        if(recent.size()==WINDOW)recent.removeFirst();
        recent.addLast(event);
        trackAdvice(event);
        totals.put(event,totals.getOrDefault(event,0L)+1);
        pending.put(event,pending.getOrDefault(event,0L)+1);
    }
    synchronized long total(Event event){return totals.getOrDefault(event,0L);}
    synchronized void bridge(boolean accepted){
        // A photo bridge has no independent metric vote. Consume the
        // solver cause here so it cannot leak into a later metric frame.
        pendingSolver=ArRecoveryStrategy.Cause.UNKNOWN;
        record(accepted?Event.PHOTO_BRIDGE_ACCEPTED:Event.PHOTO_BRIDGE_REJECTED);
        if(accepted)bridged=true;
        else resetSequence();
    }
    synchronized void resetSequence(){
        if(bridged){record(Event.BRIDGE_SEQUENCE_LOST);bridged=false;}
    }
    synchronized void discard(Event event){
        pendingSolver=ArRecoveryStrategy.Cause.UNKNOWN;
        if(event==Event.STALE_FRAME)record(Event.PATTERN_TIMING_LIMIT);
        else if(event==Event.WORKER_ERROR)record(Event.PATTERN_TECHNICAL_LIMIT);
        record(event);
        if(bridged){
            if(event==Event.STALE_FRAME)record(Event.BRIDGE_LOST_STALE_FRAME);
            else if(event==Event.MAP_CHANGED)record(Event.BRIDGE_LOST_MAP_CHANGE);
            else if(event==Event.WORKER_ERROR)record(Event.BRIDGE_LOST_WORKER_ERROR);
        }
        resetSequence();
    }
    synchronized void metricResult(boolean candidate,LocalReferenceStability.ResetCause cause,boolean verified,boolean applied){
        classifyMetricDecision(candidate,cause,verified,applied);
        if(!candidate)record(Event.NO_METRIC_POSE);
        if(cause!=LocalReferenceStability.ResetCause.NONE){
            record(Event.EVIDENCE_RESET);
            switch(cause){
                case MISSING_POSE:record(Event.RESET_MISSING_POSE);break;
                case EXPIRED:record(Event.RESET_EXPIRED);break;
                case INVALID_INPUT:record(Event.RESET_INVALID_INPUT);break;
                case ROTATION:record(Event.RESET_ROTATION);break;
                case GEOMETRY:record(Event.RESET_GEOMETRY);break;
                default:break;
            }
            if(bridged)record(Event.BRIDGE_LOST_GEOMETRIC_SEQUENCE);
            resetSequence();
        }
        if(verified){
            record(applied?Event.RESTORED:Event.APPLICATION_REJECTED);
            if(applied&&bridged){record(Event.RESTORED_AFTER_BRIDGE);bridged=false;}
            else resetSequence();
        }
    }
    synchronized String report(){
        StringBuilder b=new StringBuilder("Spatial AI · Technische Befunde (Sitzung)");
        EnumMap<Event,Integer> counts=new EnumMap<>(Event.class);
        for(Event e:recent)counts.put(e,counts.getOrDefault(e,0)+1);
        for(Event e:Event.values())if(totals.containsKey(e))
            b.append("\n").append(e.name()).append(": ").append(total(e))
                .append(" · zuletzt ").append(counts.getOrDefault(e,0));
        b.append("\nWiederkehrende Ablehnungen (mindestens 3 der letzten ").append(WINDOW).append(" Ereignisse):");
        boolean found=false;
        for(Event e:new Event[]{Event.NO_METRIC_POSE,Event.EVIDENCE_RESET,Event.STALE_FRAME,Event.MAP_CHANGED,
                Event.WORKER_ERROR,Event.APPLICATION_REJECTED,Event.PHOTO_BRIDGE_REJECTED}){
            if(counts.getOrDefault(e,0)>=3){b.append(" ").append(e.name());found=true;}
        }
        if(!found)b.append(" –");
        b.append("\nWiederkehrende Entscheidungsmuster (aktuelle Suche):");
        int before=b.length();
        for(Event e:new Event[]{Event.PATTERN_VISUAL_LIMIT,Event.PATTERN_GEOMETRY_CONFLICT,
                Event.PATTERN_TIMING_LIMIT,Event.PATTERN_TECHNICAL_LIMIT})
            if(countAdvice(e)>=3)b.append(" ").append(e.name()).append("=").append(countAdvice(e));
        if(before==b.length())b.append(" –");
        return b.append("\nFoto-Brücken: Wiederherstellung danach ist keine nachgewiesene Ursache. Schutzablehnung ist kein Beweis für einen Programmfehler.").toString();
    }
}
