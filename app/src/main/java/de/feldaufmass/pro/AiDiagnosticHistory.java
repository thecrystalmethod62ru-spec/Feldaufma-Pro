package de.feldaufmass.pro;

import java.util.ArrayDeque;

/** Bounded, allowlisted technical events. No project names, coordinates,
 * photos, speech, exception messages or user-entered strings. */
final class AiDiagnosticHistory {
    static final int CAPACITY=256;
    enum Event {
        APP_START, MAIN_RESUME, MAIN_PAUSE, AR_RESUME, AR_PAUSE,
        AR_SEARCH, AR_MANUAL_RECOMMENDED, AR_NO_REFERENCE, AR_UNAVAILABLE,
        AR_PAUSED, AR_TRACKING_WAIT, AR_MANUAL_ACTIVE, AR_IDLE,
        AR_VISUALLY_APPLIED, AR_APPLICATION_REJECTED, UNCAUGHT_EXCEPTION,
        LEARNING_MAINTENANCE_COMPLETED, LEARNING_MAINTENANCE_FAILED,
        AI_NAVIGATION_HANDLED, AI_NAVIGATION_FAILED, AI_PROFILE_DEFAULT_SAVED, AI_PROFILE_SAVE_FAILED, AI_PIPE_DIAMETER_SAVED, AI_PIPE_DIAMETER_FAILED
    }
    private static final class Entry {
        final long time;final Event event;
        Entry(long time,Event event){this.time=time;this.event=event;}
    }
    private final ArrayDeque<Entry> entries=new ArrayDeque<>(CAPACITY);
    synchronized void record(long time,Event event){
        if(time<0||event==null)return;
        if(entries.size()>=CAPACITY)entries.removeFirst();
        entries.addLast(new Entry(time,event));
    }
    synchronized int size(){return entries.size();}
    synchronized String encode(){
        StringBuilder b=new StringBuilder("1");
        for(Entry e:entries)b.append(';').append(e.time).append(',').append(e.event.name());
        return b.toString();
    }
    static AiDiagnosticHistory decode(String raw){
        AiDiagnosticHistory h=new AiDiagnosticHistory();
        if(raw==null||raw.length()>32768)return h;
        String[] parts=raw.split(";",-1);
        if(!"1".equals(parts[0])||parts.length>CAPACITY+1)return h;
        try{
            for(int i=1;i<parts.length;i++){
                String[] row=parts[i].split(",",-1);
                if(row.length!=2)throw new IllegalArgumentException();
                long time=Long.parseLong(row[0]);if(time<0)throw new IllegalArgumentException();
                h.record(time,Event.valueOf(row[1]));
            }
            return h;
        }catch(RuntimeException invalid){return new AiDiagnosticHistory();}
    }
    synchronized String report(){
        StringBuilder b=new StringBuilder("Feldaufmaß AI · Diagnose\n");
        b.append("Technische Ereignisse: ").append(entries.size()).append('/').append(CAPACITY)
            .append("\nZeit: Unix-Millisekunden (UTC)\n");
        for(Entry e:entries)b.append(e.time).append(" · ").append(e.event.name()).append('\n');
        return b.toString();
    }
}
