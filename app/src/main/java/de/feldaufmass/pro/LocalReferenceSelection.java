package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.opencv.core.Mat;
import org.opencv.core.Point3;

/** Selects a spatially distributed matching set in project coordinates. */
final class LocalReferenceSelection {
    static String cell(Point3 p,double size){
        return (long)Math.floor(p.x/size)+":"+(long)Math.floor(p.y/size)+":"+(long)Math.floor(p.z/size);
    }

    static LocalReferenceLandmarks shortlist(LocalReferenceLandmarks source){
        int repeated=0;
        for(int i=0;i<source.points.size();i++)if(source.support(i)>1)repeated++;
        boolean preferRepeated=repeated>=36&&source.points.size()<=3000;
        if(!preferRepeated&&source.points.size()<=3000)return null;
        Map<String,List<Integer>> zones=new LinkedHashMap<>();
        for(int i=0;i<source.points.size();i++){
            if(preferRepeated&&source.support(i)<=1)continue;
            String zone=cell(source.points.get(i),4.0);
            zones.computeIfAbsent(zone,k->new ArrayList<>()).add(i);
        }
        List<List<Integer>> active=new ArrayList<>(zones.values());
        for(List<Integer> zone:active)
            zone.sort((a,b)->Integer.compare(source.support(b),source.support(a)));
        LocalReferenceLandmarks result=new LocalReferenceLandmarks();
        try{
            for(int rank=0;!active.isEmpty()&&result.points.size()<3000;rank++){
                java.util.Iterator<List<Integer>> it=active.iterator();
                while(it.hasNext()&&result.points.size()<3000){
                    List<Integer> zone=it.next();
                    int index=zone.get(rank);
                    Mat row=source.descriptors.row(index);
                    try{result.descriptors.push_back(row);}finally{row.release();}
                    result.points.add(source.points.get(index));
                    if(rank+1==zone.size())it.remove();
                }
            }
            return result;
        }catch(RuntimeException e){result.close();throw e;}
    }

    // Only the immutable seed can authorize new geometry. A later extension
    // must never become the sole evidence for another coordinate-frame shift.
    static final class Evidence {
        final java.util.BitSet points=new java.util.BitSet(), views=new java.util.BitSet();
        final java.util.Set<Integer> confirmed=new java.util.HashSet<>();
    }

    static Evidence seedAgreement(LocalReferenceLandmarks seed, LocalReferenceLandmarks fresh,List<Integer> viewEnds){
        Map<String,List<Integer>> grid=new HashMap<>();
        for(int i=0;i<seed.seedCount;i++)
            grid.computeIfAbsent(cell(seed.points.get(i),0.05),k->new ArrayList<>()).add(i);
        byte[] reference=new byte[seed.seedCount*32], observations=new byte[fresh.points.size()*32];
        seed.descriptors.get(0,0,reference);
        fresh.descriptors.get(0,0,observations);
        int[] matched=new int[fresh.points.size()];
        for(int i=0;i<fresh.points.size();i++){
            Point3 p=fresh.points.get(i);
            long x=(long)Math.floor(p.x/0.05),y=(long)Math.floor(p.y/0.05),z=(long)Math.floor(p.z/0.05);
            int best=-1,bestScore=49;
            for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++){
                List<Integer> near=grid.get((x+dx)+":"+(y+dy)+":"+(z+dz));
                if(near==null)continue;
                for(int j:near){
                    Point3 q=seed.points.get(j);
                    double a=q.x-p.x,b=q.y-p.y,c=q.z-p.z;
                    if(a*a+b*b+c*c>0.0016)continue;
                    int bits=0;
                    for(int k=0;k<32&&bits<bestScore;k++)
                        bits+=Integer.bitCount((reference[j*32+k]^observations[i*32+k])&255);
                    if(bits<bestScore){bestScore=bits;best=j;}
                }
            }
            matched[i]=best;
        }
        return verifyViews(seed.points,matched,viewEnds);
    }

    static Evidence verifyViews(List<Point3> seed,int[] matched,List<Integer> viewEnds){
        Evidence result=new Evidence();
        int start=0;
        for(int view=0;view<viewEnds.size();view++){
            int end=viewEnds.get(view);
            java.util.Set<Integer> confirmed=new java.util.HashSet<>();
            java.util.Set<String> coverage=new java.util.HashSet<>();
            for(int i=start;i<end;i++){
                int j=matched[i];
                if(j>=0&&confirmed.add(j))coverage.add(cell(seed.get(j),0.25));
            }
            if(confirmed.size()>=8&&coverage.size()>=4){
                result.points.set(start,end);
                result.views.set(view);
                result.confirmed.addAll(confirmed);
            }
            start=end;
        }
        return result;
    }
}
