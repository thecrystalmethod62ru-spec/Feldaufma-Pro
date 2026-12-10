package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Locale;

/** Untrusted user examples for review, never executable instructions or learned facts. */
final class AiQuestionHistory {
    static final int CAPACITY=80, MAX_PHRASE=240;
    enum Reason { UNKNOWN_INTENT, MISSING_OBJECT, MISSING_DATA, UNSUPPORTED_RELATION, USER_CORRECTION }
    private static final class Entry {
        final Reason reason;final String phrase;
        Entry(Reason reason,String phrase){this.reason=reason;this.phrase=phrase;}
    }
    private final ArrayList<Entry> entries=new ArrayList<>();
    synchronized boolean record(Reason reason,String phrase){
        if(reason==null||phrase==null||phrase.length()>MAX_PHRASE)return false;
        String cleaned=phrase.replaceAll("[\\p{Cntrl}\\s]+"," ").trim();
        if(cleaned.isEmpty())return false;
        for(Entry e:entries)if(e.reason==reason&&e.phrase.equalsIgnoreCase(cleaned))return false;
        if(entries.size()==CAPACITY)entries.remove(0);
        entries.add(new Entry(reason,cleaned));return true;
    }
    synchronized int size(){return entries.size();}
    synchronized String encode(){
        StringBuilder b=new StringBuilder("1\n");
        for(Entry e:entries)b.append(e.reason.name()).append('\t').append(e.phrase).append('\n');
        return b.toString();
    }
    static AiQuestionHistory decode(String raw){
        AiQuestionHistory h=new AiQuestionHistory();
        if(raw==null||raw.length()>CAPACITY*(MAX_PHRASE+48)+2)return h;
        String[] lines=raw.split("\n",-1);
        if(lines.length<2||!"1".equals(lines[0])||lines.length>CAPACITY+2||!lines[lines.length-1].isEmpty())return h;
        try{
            for(int i=1;i<lines.length-1;i++){
                int tab=lines[i].indexOf('\t');
                if(tab<=0||!h.record(Reason.valueOf(lines[i].substring(0,tab)),lines[i].substring(tab+1)))return new AiQuestionHistory();
            }
            return h;
        }catch(RuntimeException invalid){return new AiQuestionHistory();}
    }
    synchronized String report(){
        StringBuilder b=new StringBuilder("Feldaufmaß AI · Lernbeispiele (ungeprüft / непроверенные)\n");
        for(Entry e:entries)b.append(e.reason.name()).append(" | ").append(e.phrase).append('\n');
        return b.toString();
    }
}
