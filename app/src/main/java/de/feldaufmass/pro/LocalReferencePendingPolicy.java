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
    // Count distinct viewpoints, not alternating repeated frames of one scene.
    // The thresholds match the existing consecutive-view capture gate.
    static boolean repeatsView(List<float[]> views,float[] position,float[] quaternion){
        if(views==null||position==null||position.length!=3||quaternion==null||quaternion.length!=4)return false;
        for(float[] v:views){
            if(v==null||v.length!=7)continue;
            double dx=(double)v[0]-position[0],dy=(double)v[1]-position[1],dz=(double)v[2]-position[2];
            if(!(dx*dx+dy*dy+dz*dz<.0144))continue;
            double dot=0,a=0,b=0;
            for(int i=0;i<4;i++){dot+=(double)v[3+i]*quaternion[i];a+=(double)v[3+i]*v[3+i];b+=(double)quaternion[i]*quaternion[i];}
            if(a>0&&b>0&&Math.abs(dot)/Math.sqrt(a*b)>Math.cos(Math.toRadians(6)))return true;
        }
        return false;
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
