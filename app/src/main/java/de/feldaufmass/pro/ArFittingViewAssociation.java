package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Read-only association of fitting candidates in a verified metric workspace.
 * Coordinates must be independently localized object centres, not ray hits
 * on different visible surfaces or image centroids. No project edits.
 * Workspace revision must change on registration/coordinate discontinuities.
 */
final class ArFittingViewAssociation {
    static final double MAX_UNCERTAINTY_M=.05, MAX_DISTANCE_M=.10;
    static final long MAX_GAP_NS=10_000_000_000L;
    static final class Observation {
        final String workspaceRevision, id;
        final long frameNs;
        final double x,y,z,uncertaintyM;
        final boolean verified;
        Observation(String workspaceRevision,String id,long frameNs,double x,double y,double z,
                    double uncertaintyM,boolean verified){
            this.workspaceRevision=workspaceRevision;this.id=id;this.frameNs=frameNs;
            this.x=x;this.y=y;this.z=z;this.uncertaintyM=uncertaintyM;this.verified=verified;
        }
        boolean usable(){
            return verified&&workspaceRevision!=null&&!workspaceRevision.isEmpty()
                    &&id!=null&&!id.isEmpty()&&frameNs>0
                    &&Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(z)
                    &&Double.isFinite(uncertaintyM)&&uncertaintyM>0&&uncertaintyM<=MAX_UNCERTAINTY_M;
        }
    }
    static final class Pair {
        final String previousId,currentId;
        final double distanceM;
        Pair(Observation a,Observation b,double d){previousId=a.id;currentId=b.id;distanceM=d;}
    }
    private static double distance(Observation a,Observation b){
        return Math.hypot(Math.hypot(a.x-b.x,a.y-b.y),a.z-b.z);
    }
    private static boolean possible(Observation a,Observation b){
        if(!a.usable()||!b.usable()||!a.workspaceRevision.equals(b.workspaceRevision)
                ||b.frameNs<=a.frameNs||b.frameNs-a.frameNs>MAX_GAP_NS)return false;
        // Intersect uncertainty regions. No labels or size priors: conflicting
        // recognition of the same physical object is evidence to retain.
        return distance(a,b)<=Math.min(MAX_DISTANCE_M,a.uncertaintyM+b.uncertaintyM);
    }
    static final int MAX_TRACK_OBSERVATIONS=32;
    static final long MAX_TRACK_AGE_NS=30_000_000_000L;
    /** Validate a proposed extension after mutually unique frame association.
     * Keep the original observation; never slide the baseline or shrink the
     * reported uncertainty based on correlated ARCore measurements.
     * A rejected or exhausted track needs independent re-localization.
     */
    static boolean canExtendTrack(List<Observation> history,Observation next){
        if(history==null||history.isEmpty()||history.size()>=MAX_TRACK_OBSERVATIONS
                ||next==null||!next.usable())return false;
        Observation first=history.get(0);
        if(first==null||!first.usable()||next.frameNs<=first.frameNs
                ||next.frameNs-first.frameNs>MAX_TRACK_AGE_NS)return false;
        Observation previous=null;
        for(int i=0;i<history.size();i++){
            Observation a=history.get(i);
            if(a==null||!a.usable()||!first.workspaceRevision.equals(a.workspaceRevision)
                    ||!first.workspaceRevision.equals(next.workspaceRevision))return false;
            if(previous!=null&&!possible(previous,a))return false;
            // Revalidate all historical pairs, not only the incoming sample.
            // Pairwise overlap is necessary, not proof of a shared 3-D centre.
            for(int j=0;j<i;j++){
                Observation b=history.get(j);
                if(distance(a,b)>Math.min(MAX_DISTANCE_M,a.uncertaintyM+b.uncertaintyM))return false;
            }
            if(distance(a,next)>Math.min(MAX_DISTANCE_M,a.uncertaintyM+next.uncertaintyM))return false;
            previous=a;
        }
        return possible(previous,next);
    }
    /** Only extend mutually unique frame matches whose complete history also
     * agrees. A rejected history is not removed before matching neighbours,
     * because doing so could create a false unique match. */
    static List<Pair> associateTracks(List<List<Observation>> histories,List<Observation> current){
        if(histories==null||histories.size()>128||!coherentFrame(current))return Collections.emptyList();
        List<Observation> latest=new ArrayList<>();
        for(List<Observation> history:histories){
            if(history==null||history.isEmpty()||history.size()>MAX_TRACK_OBSERVATIONS)return Collections.emptyList();
            latest.add(history.get(history.size()-1));
        }
        List<Pair> safe=new ArrayList<>();
        for(Pair pair:associate(latest,current)){
            for(int i=0;i<latest.size();i++)if(pair.previousId.equals(latest.get(i).id)){
                for(Observation next:current)if(pair.currentId.equals(next.id)
                        &&canExtendTrack(histories.get(i),next))safe.add(pair);
            }
        }
        return Collections.unmodifiableList(safe);
    }
    private static boolean coherentFrame(List<Observation> rows){
        if(rows==null||rows.size()>128)return false;
        Set<String> ids=new HashSet<>();
        if(rows.isEmpty())return true;
        Observation first=rows.get(0);
        if(first==null||first.workspaceRevision==null)return false;
        for(Observation row:rows)
            if(row==null||row.id==null||!ids.add(row.id)||row.frameNs!=first.frameNs
                    ||!first.workspaceRevision.equals(row.workspaceRevision))return false;
        return true;
    }
    /** Accept only mutually unique possible associations. Close neighbours
     * cause abstention, even if a nearest-neighbour winner exists. */
    static List<Pair> associate(List<Observation> previous,List<Observation> current){
        if(!coherentFrame(previous)||!coherentFrame(current))return Collections.emptyList();
        int n=previous.size(),m=current.size();
        int[] left=new int[n],right=new int[m],candidate=new int[n];
        for(int i=0;i<n;i++)for(int j=0;j<m;j++)if(possible(previous.get(i),current.get(j))){
            left[i]++;right[j]++;candidate[i]=j;
        }
        List<Pair> pairs=new ArrayList<>();
        for(int i=0;i<n;i++)if(left[i]==1&&right[candidate[i]]==1){
            Observation a=previous.get(i),b=current.get(candidate[i]);
            pairs.add(new Pair(a,b,distance(a,b)));
        }
        return Collections.unmodifiableList(pairs);
    }
}
