package de.feldaufmass.pro;

import java.util.LinkedHashMap;

/** Rate limit optional disk-backed witness comparisons, not metric search.
 * History can request a global search at most once per cell per interval.
 * Ordinary global cadence, geometry and failure-driven search are unchanged. */
final class ArWitnessHistoryCheck {
    private static final long INTERVAL_NS=4_000_000_000L;
    private static final int CAPACITY=16;
    private final LinkedHashMap<String,Long> checked=new LinkedHashMap<>(16,.75f,true);
    private long revision=-1,last=-1;
    boolean allow(long timestamp,long rev,double[] center){
        String key=ArCoverageMemory.key(center);
        if(timestamp<=0||key==null)return false;
        if(rev!=revision||timestamp<last){reset();revision=rev;}
        last=timestamp;
        Long prior=checked.get(key);
        if(prior!=null&&timestamp-prior<INTERVAL_NS)return false;
        checked.put(key,timestamp);
        while(checked.size()>CAPACITY)checked.remove(checked.keySet().iterator().next());
        return true;
    }
    void reset(){checked.clear();revision=-1;last=-1;}
}
