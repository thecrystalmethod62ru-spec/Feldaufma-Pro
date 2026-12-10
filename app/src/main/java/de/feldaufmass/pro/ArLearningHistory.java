package de.feldaufmass.pro;

import java.util.ArrayDeque;
import java.util.Locale;

/** Bounded local experience log. Visual confirmation is not surveyed ground truth.
 * No camera images, coordinates, project geometry or descriptors are stored here. */
final class ArLearningHistory {
    enum Method { UNKNOWN, NEARBY, GLOBAL, NEARBY_THEN_GLOBAL }
    enum Outcome { MISS, CANDIDATE, VISUALLY_APPLIED, APPLICATION_REJECTED }
    static final int CAPACITY=256;
    static final class Event {
        final Method method;final Outcome outcome;final int millis;final boolean provisional,advanced;
        Event(Method m,Outcome o,long millis,boolean provisional,boolean advanced){
            if(m==null||o==null||millis<0||(advanced&&m!=Method.GLOBAL))throw new IllegalArgumentException("Ungültiges Lernergebnis");
            method=m;outcome=o;this.millis=(int)Math.min(millis,60000);this.provisional=provisional;this.advanced=advanced;
        }
    }
    static final class Stats {
        int attempts,candidates,applied,rejected;long millis;
        double averageMs(){return attempts==0?0:(double)millis/attempts;}
    }
    private final ArrayDeque<Event> events=new ArrayDeque<>(CAPACITY);
    synchronized void record(Method method,Outcome outcome,long millis,boolean provisional){
        record(method,outcome,millis,provisional,false);
    }
    synchronized void record(Method method,Outcome outcome,long millis,boolean provisional,boolean advanced){
        Event e=new Event(method,outcome,millis,provisional,advanced);
        if(events.size()==CAPACITY)events.removeFirst();
        events.addLast(e);
    }
    synchronized int size(){return events.size();}
    synchronized Stats stats(Method method,boolean provisional){
        Stats s=new Stats();
        for(Event e:events){
            if(e.method!=method||e.provisional!=provisional)continue;
            s.attempts++;s.millis+=e.millis;
            if(e.outcome!=Outcome.MISS)s.candidates++;
            if(e.outcome==Outcome.VISUALLY_APPLIED)s.applied++;
            if(e.outcome==Outcome.APPLICATION_REJECTED)s.rejected++;
        }
        return s;
    }
    synchronized Stats advancedStats(boolean provisional,boolean advanced){
        Stats s=new Stats();
        for(Event e:events){
            if(e.provisional!=provisional||e.method!=Method.GLOBAL||e.advanced!=advanced)continue;
            s.attempts++;s.millis+=e.millis;
            if(e.outcome==Outcome.CANDIDATE||e.outcome==Outcome.VISUALLY_APPLIED)s.candidates++;
            if(e.outcome==Outcome.VISUALLY_APPLIED)s.applied++;
            if(e.outcome==Outcome.APPLICATION_REJECTED)s.rejected++;
        }
        return s;
    }
    // A conservative veto of OPTIONAL acceleration only. Inspect the most
    // recent 24 same-scope observations; old failures naturally age out.
    // Standard global verification is never delayed. No claim of causality.
    synchronized boolean allowOptionalAcceleration(boolean provisional){
        int seen=0,advanced=0,usable=0;
        java.util.Iterator<Event> it=events.descendingIterator();
        while(it.hasNext()&&seen<24){
            Event e=it.next();
            if(e.provisional!=provisional||e.method==Method.UNKNOWN)continue;
            seen++;
            if(!e.advanced)continue;
            advanced++;
            if(e.outcome==Outcome.CANDIDATE||e.outcome==Outcome.VISUALLY_APPLIED)usable++;
        }
        return advanced<6||4*usable>=advanced;
    }
    // Only search scheduling learns. A candidate is not ground truth and
    // history can never reduce the frequency of global verification.
    static final int DEFAULT_GLOBAL_INTERVAL=4;
    synchronized int globalInterval(boolean provisional){
        int local=0,localFailures=0,global=0,globalCandidates=0;
        // Limit the policy to recent observations in the same map scope.
        java.util.Iterator<Event> it=events.descendingIterator();
        int recent=0;
        while(it.hasNext()&&recent<48){
            Event e=it.next();
            if(e.provisional!=provisional||e.method==Method.UNKNOWN)continue;
            recent++;
            if(e.method==Method.NEARBY||e.method==Method.NEARBY_THEN_GLOBAL){
                local++;
                if(e.method==Method.NEARBY_THEN_GLOBAL||e.outcome==Outcome.MISS||e.outcome==Outcome.APPLICATION_REJECTED)localFailures++;
            }
            if(e.method==Method.GLOBAL||e.method==Method.NEARBY_THEN_GLOBAL){
                global++;
                if(e.outcome==Outcome.CANDIDATE||e.outcome==Outcome.VISUALLY_APPLIED)globalCandidates++;
            }
        }
        if(local<8||global<4||2*globalCandidates<global)return DEFAULT_GLOBAL_INTERVAL;
        if(4*localFailures>=3*local)return 2;
        if(2*localFailures>=local)return 3;
        return DEFAULT_GLOBAL_INTERVAL;
    }
    static boolean globalDue(boolean localAvailable,int consecutiveLocal,int interval){
        int safe=Math.max(2,Math.min(DEFAULT_GLOBAL_INTERVAL,interval));
        return !localAvailable||consecutiveLocal>=safe-1;
    }
    synchronized String encode(){
        // Extend existing version 1 rows without dropping earlier histories.
        StringBuilder b=new StringBuilder("1");
        for(Event e:events){
            b.append(';').append(e.method.name()).append(',').append(e.outcome.name())
                .append(',').append(e.millis).append(',').append(e.provisional?'1':'0');
            if(e.advanced)b.append(",1");
        }
        return b.toString();
    }
    static ArLearningHistory decode(String raw){
        ArLearningHistory h=new ArLearningHistory();
        if(raw==null||raw.length()>32768)return h;
        String[] rows=raw.split(";",-1);
        if(!"1".equals(rows[0])||rows.length>CAPACITY+1)return h;
        try{
            for(int i=1;i<rows.length;i++){
                String[] row=rows[i].split(",",-1);
                if((row.length!=4&&row.length!=5)||(!"0".equals(row[3])&&!"1".equals(row[3]))
                        ||(row.length==5&&!"1".equals(row[4])))throw new IllegalArgumentException();
                h.record(Method.valueOf(row[0]),Outcome.valueOf(row[1]),Long.parseLong(row[2]),"1".equals(row[3]),row.length==5);
            }
            return h;
        }catch(RuntimeException invalid){return new ArLearningHistory();}
    }
    synchronized String report(){
        StringBuilder b=new StringBuilder("AR-Assistent · Lernhistorie: ").append(events.size()).append("/").append(CAPACITY)
            .append(" Versuche (visuell, keine absolute Genauigkeitsprüfung)");
        for(boolean provisional:new boolean[]{false,true})for(Method method:Method.values()){
            Stats s=stats(method,provisional);if(s.attempts==0)continue;
            b.append(String.format(Locale.GERMANY,"\n%s · %s: %d Versuche, %d Kandidaten, %d übernommen, %d abgelehnt, Ø %.0f ms",
                provisional?"Vorläufige Karte":"Originalkarte",method.name(),s.attempts,s.candidates,s.applied,s.rejected,s.averageMs()));
        }
        for(boolean provisional:new boolean[]{false,true}){
            Stats normal=advancedStats(provisional,false),extra=advancedStats(provisional,true);
            if(extra.attempts==0)continue;
            b.append(String.format(Locale.GERMANY,"\n%s · regulär global: %d Versuche, %d Kandidaten, %d übernommen, Ø %.0f ms; vorgezogen global: %d Versuche, %d Kandidaten, %d übernommen, Ø %.0f ms · optionale Beschleunigung %s (keine Kausalbewertung)",
                provisional?"Vorläufige Karte":"Originalkarte",normal.attempts,normal.candidates,normal.applied,normal.averageMs(),
                extra.attempts,extra.candidates,extra.applied,extra.averageMs(),allowOptionalAcceleration(provisional)?"zulässig":"vorübergehend ausgesetzt"));
        }
        b.append("\nGlobale Suchprüfung: Originalkarte jedes ").append(globalInterval(false))
            .append(". Bild / vorläufige Karte jedes ").append(globalInterval(true)).append(". Bild (spätestens)");
        return b.toString();
    }
}
