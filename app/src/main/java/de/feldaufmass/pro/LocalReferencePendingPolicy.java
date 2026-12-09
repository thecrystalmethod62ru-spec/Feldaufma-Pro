package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Unverified views are session-local and never part of the recovery map. */
final class LocalReferencePendingPolicy {
    static final int MAX_POINTS=6000, MAX_VIEWS=64;
    private boolean fresh;
    void observed(){fresh=true;}
    void attempted(){fresh=false;}
    void reset(){fresh=false;}
    boolean ready(int views,int points,int minViews,int minPoints){
        return fresh&&views>=minViews&&points>=minPoints;
    }
    // Evict entire oldest views, keeping descriptor and viewpoint boundaries aligned.
    static int firstToKeep(List<Integer> ends,int incoming){
        int total=ends.isEmpty()?0:ends.get(ends.size()-1);
        int start=0,removed=0;
        int bounded=Math.min(MAX_POINTS,Math.max(0,incoming));
        while(start<ends.size()&&(total-removed+bounded>MAX_POINTS
                ||ends.size()-start+1>MAX_VIEWS))removed=ends.get(start++);
        return start;
    }
    static BitSet suffix(int views,int first){
        BitSet keep=new BitSet(views);keep.set(first,views);return keep;
    }
    // Never re-use a previously accepted view as a second independent witness,
    // even if some zones within that view were not accepted.
    static BitSet unverified(int views,BitSet accepted){
        BitSet keep=suffix(views,0);keep.andNot(accepted);return keep;
    }
    static List<Integer> compactEnds(List<Integer> ends,BitSet keep){
        List<Integer> result=new ArrayList<>();int begin=0,total=0;
        for(int i=0;i<ends.size();i++){
            int end=ends.get(i);
            if(keep.get(i)){total+=end-begin;result.add(total);}
            begin=end;
        }
        return result;
    }
}
