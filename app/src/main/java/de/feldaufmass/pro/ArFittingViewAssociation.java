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
