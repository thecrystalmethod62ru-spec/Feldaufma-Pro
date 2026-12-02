package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Independent horizontal station intervals in metres, not profile sections.
 * Unclassified route remains UNKNOWN. Later observations replace overlapping ranges.
 */
final class ArConstructionState {
    enum State { UNKNOWN, OPEN, PARTIAL, CLOSED }
    static final class Range {
        final double from,to,fillHeight;
        final State state;
        Range(double from,double to,State state,double fillHeight){
            if(!Double.isFinite(from)||!Double.isFinite(to)||from<0||to<=from||state==null||
                !Double.isFinite(fillHeight)||fillHeight<0)throw new IllegalArgumentException("Ungültiger Bauzustand");
            this.from=from;this.to=to;this.state=state;
            this.fillHeight=state==State.PARTIAL?fillHeight:0;
        }
    }
    private List<Range> ranges=Collections.emptyList();
    synchronized List<Range> snapshot(){return ranges;}
    synchronized void set(double from,double to,State state,double height,double routeLength){
        Range replacement=new Range(from,to,state,height);
        if(!Double.isFinite(routeLength)||to>routeLength+1e-8)throw new IllegalArgumentException("Station außerhalb der Trasse");
        List<Range> next=new ArrayList<>();
        for(Range old:ranges){
            if(old.to<=from||old.from>=to){next.add(old);continue;}
            if(old.from<from)next.add(new Range(old.from,from,old.state,old.fillHeight));
            if(old.to>to)next.add(new Range(to,old.to,old.state,old.fillHeight));
        }
        if(state!=State.UNKNOWN)next.add(replacement);
        next.sort(java.util.Comparator.comparingDouble(r->r.from));
        List<Range> merged=new ArrayList<>();
        for(Range r:next){
            Range last=merged.isEmpty()?null:merged.get(merged.size()-1);
            if(last!=null&&last.to==r.from&&last.state==r.state&&last.fillHeight==r.fillHeight)
                merged.set(merged.size()-1,new Range(last.from,r.to,r.state,r.fillHeight));
            else merged.add(r);
        }
        ranges=Collections.unmodifiableList(merged);
    }
    synchronized Range at(double station){
        for(Range r:ranges)if(station>=r.from&&station<r.to)return r;
        return null;
    }
    synchronized void clear(){ranges=Collections.emptyList();}
}
