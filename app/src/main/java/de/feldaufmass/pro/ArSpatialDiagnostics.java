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
        BRIDGE_LOST_STALE_FRAME, BRIDGE_LOST_MAP_CHANGE, BRIDGE_LOST_WORKER_ERROR, BRIDGE_LOST_GEOMETRIC_SEQUENCE
    }
    private static final int WINDOW=128;
    private final ArrayDeque<Event> recent=new ArrayDeque<>(WINDOW);
    private final EnumMap<Event,Long> totals=new EnumMap<>(Event.class);
    private boolean bridged;
    private final EnumMap<Event,Long> pending=new EnumMap<>(Event.class);
    private long diagnosticGeneration=-1;
    synchronized void syncGeneration(long generation){
        if(diagnosticGeneration!=generation){pending.clear();bridged=false;diagnosticGeneration=generation;}
    }
    synchronized EnumMap<Event,Long> drain(long generation){
        syncGeneration(generation);
        EnumMap<Event,Long> result=new EnumMap<>(pending);pending.clear();return result;
    }
    synchronized void record(Event event){
        if(recent.size()==WINDOW)recent.removeFirst();
        recent.addLast(event);
        totals.put(event,totals.getOrDefault(event,0L)+1);
        pending.put(event,pending.getOrDefault(event,0L)+1);
    }
    synchronized long total(Event event){return totals.getOrDefault(event,0L);}
    synchronized void bridge(boolean accepted){
        record(accepted?Event.PHOTO_BRIDGE_ACCEPTED:Event.PHOTO_BRIDGE_REJECTED);
        if(accepted)bridged=true;
        else resetSequence();
    }
    synchronized void resetSequence(){
        if(bridged){record(Event.BRIDGE_SEQUENCE_LOST);bridged=false;}
    }
    synchronized void discard(Event event){
        record(event);
        if(bridged){
            if(event==Event.STALE_FRAME)record(Event.BRIDGE_LOST_STALE_FRAME);
            else if(event==Event.MAP_CHANGED)record(Event.BRIDGE_LOST_MAP_CHANGE);
            else if(event==Event.WORKER_ERROR)record(Event.BRIDGE_LOST_WORKER_ERROR);
        }
        resetSequence();
    }
    synchronized void metricResult(boolean candidate,LocalReferenceStability.ResetCause cause,boolean verified,boolean applied){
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
        return b.append("\nFoto-Brücken: Wiederherstellung danach ist keine nachgewiesene Ursache. Schutzablehnung ist kein Beweis für einen Programmfehler.").toString();
    }
}
