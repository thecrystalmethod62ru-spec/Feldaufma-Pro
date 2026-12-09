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

    // Four-metre spatial pages. Keep original row indices because seed and
    // support metadata are indexed by the same persistent landmark order.
    static final int PAGE_ROWS=128;
    static List<List<Integer>> spatialPages(List<Point3> points){
        Map<String,List<Integer>> cells=new LinkedHashMap<>();
        for(int i=0;i<points.size();i++)
            cells.computeIfAbsent(cell(points.get(i),4),k->new ArrayList<>()).add(i);
        List<List<Integer>> pages=new ArrayList<>();
        for(List<Integer> rows:cells.values())
            for(int start=0;start<rows.size();start+=PAGE_ROWS)
                pages.add(new ArrayList<>(rows.subList(start,Math.min(rows.size(),start+PAGE_ROWS))));
        return pages;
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

    // Older maps may contain non-seed points whose link history was never recorded.
    static final int UNKNOWN_LEVEL=Integer.MAX_VALUE;
    static final class Evidence {
        final java.util.BitSet points=new java.util.BitSet(), views=new java.util.BitSet();
        final java.util.Map<Integer,Integer> shorterPaths=new HashMap<>();
        final int[] levels;
        // Translation of newly observed landmarks only, in project metres.
        final double[] correction=new double[3];
        Evidence(int count){levels=new int[count];}
        final java.util.Set<Integer> confirmed=new java.util.HashSet<>();
    }

    static Evidence overlapAgreement(LocalReferenceLandmarks seed, LocalReferenceLandmarks fresh,List<Integer> viewEnds){
        Map<String,List<Integer>> grid=new HashMap<>();
        for(int i=0;i<seed.points.size();i++)
            grid.computeIfAbsent(cell(seed.points.get(i),0.05),k->new ArrayList<>()).add(i);
        byte[] reference=new byte[seed.points.size()*32], observations=new byte[fresh.points.size()*32];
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
                    double limit=j<seed.seedCount?0.04:0.02;
                    if(a*a+b*b+c*c>limit*limit)continue;
                    int bits=0;
                    for(int k=0;k<32&&bits<bestScore;k++)
                        bits+=Integer.bitCount((reference[j*32+k]^observations[i*32+k])&255);
                    if(bits<bestScore){bestScore=bits;best=j;}
                }
            }
            matched[i]=best;
        }
        int count=seed.points.size();
        int[] levels=new int[count],support=new int[count];
        for(int i=0;i<count;i++){levels[i]=seed.anchorLevel(i);support[i]=seed.support(i);}
        Evidence raw=verifyViews(seed.points,fresh.points,matched,viewEnds,levels,support);
        double[] correction=consistentTranslation(seed.points,fresh.points,matched,viewEnds,levels,support,raw);
        if(correction==null)return raw;
        List<Point3> corrected=new ArrayList<>(fresh.points.size());
        int[] checked=matched.clone();
        for(int i=0;i<fresh.points.size();i++){
            Point3 p=translated(fresh.points.get(i),correction);
            corrected.add(p);
            int j=checked[i];
            if(j>=0){
                Point3 q=seed.points.get(j);
                double x=p.x-q.x,y=p.y-q.y,z=p.z-q.z;
                double limit=j<seed.seedCount?0.04:0.02;
                if(x*x+y*y+z*z>limit*limit)checked[i]=-1;
            }
        }
        Evidence verified=verifyViews(seed.points,corrected,checked,viewEnds,levels,support);
        // Corrections must not rescue a rejected zone, alter the accepted
        // witness set, or weaken any previously verified chain.
        if(!verified.points.equals(raw.points)||!verified.views.equals(raw.views)
                ||!verified.confirmed.equals(raw.confirmed)||!verified.shorterPaths.equals(raw.shorterPaths)
                ||!java.util.Arrays.equals(verified.levels,raw.levels))return raw;
        System.arraycopy(correction,0,verified.correction,0,3);
        return verified;
    }

    static Point3 translated(Point3 p,double[] correction){
        return new Point3(p.x+correction[0],p.y+correction[1],p.z+correction[2]);
    }
    // Estimate a small, coherent bias from already accepted views. Multiple
    // views and distributed repeated witnesses must independently agree.
    // No rotation/scale or historical coordinates are modified.
    static double[] consistentTranslation(List<Point3> saved,List<Point3> fresh,int[] matched,
            List<Integer> viewEnds,int[] levels,int[] support,Evidence raw){
        List<double[]> offsets=new ArrayList<>();
        int start=0;
        for(int view=0;view<viewEnds.size();view++){
            int end=viewEnds.get(view);
            if(raw.views.get(view)){
                Map<Integer,Integer> unique=new LinkedHashMap<>();
                java.util.Set<String> fine=new java.util.HashSet<>(),coarse=new java.util.HashSet<>();
                List<Point3> witnesses=new ArrayList<>();
                for(int i=start;i<end;i++){
                    int j=matched[i];
                    if(j<0||!raw.points.get(i)||!raw.confirmed.contains(j)
                            ||support[j]<2||levels[j]==UNKNOWN_LEVEL||unique.containsKey(j))continue;
                    Point3 p=saved.get(j);
                    if(!fine.add(cell(p,0.025)))continue;
                    unique.put(j,i);coarse.add(cell(p,0.25));witnesses.add(p);
                }
                if(unique.size()>=12&&coarse.size()>=6&&spansSurface(witnesses)){
                    double[] offset=new double[3];
                    for(Map.Entry<Integer,Integer> pair:unique.entrySet()){
                        Point3 a=saved.get(pair.getKey()),b=fresh.get(pair.getValue());
                        offset[0]+=a.x-b.x;offset[1]+=a.y-b.y;offset[2]+=a.z-b.z;
                    }
                    for(int axis=0;axis<3;axis++)offset[axis]/=unique.size();
                    double scatter=0;
                    for(Map.Entry<Integer,Integer> pair:unique.entrySet()){
                        Point3 a=saved.get(pair.getKey()),b=translated(fresh.get(pair.getValue()),offset);
                        double x=a.x-b.x,y=a.y-b.y,z=a.z-b.z;
                        scatter+=x*x+y*y+z*z;
                    }
                    if(!Double.isFinite(scatter)||scatter/unique.size()>0.008*0.008)return null;
                    offsets.add(offset);
                }
            }
            start=end;
        }
        if(offsets.size()<2)return null;
        double[] result=new double[3];
        for(double[] p:offsets)for(int a=0;a<3;a++)result[a]+=p[a]/offsets.size();
        double magnitude=Math.sqrt(result[0]*result[0]+result[1]*result[1]+result[2]*result[2]);
        if(!Double.isFinite(magnitude)||magnitude<0.002||magnitude>0.01)return null;
        for(double[] p:offsets){
            double x=p[0]-result[0],y=p[1]-result[1],z=p[2]-result[2];
            if(x*x+y*y+z*z>0.004*0.004)return null;
        }
        return result;
    }

    private static boolean adjacent(Point3 a,Point3 b){
        return Math.abs(Math.floor(a.x/4)-Math.floor(b.x/4))<=1
            && Math.abs(Math.floor(a.y/4)-Math.floor(b.y/4))<=1
            && Math.abs(Math.floor(a.z/4)-Math.floor(b.z/4))<=1;
    }

    // A long straight edge can supply many matches but weak rotational control.
    private static boolean spansSurface(List<Point3> witnesses){
        Point3 origin=witnesses.get(0),end=origin;
        double spanSquared=0;
        for(Point3 p:witnesses){
            double x=p.x-origin.x,y=p.y-origin.y,z=p.z-origin.z;
            double distance=x*x+y*y+z*z;
            if(distance>spanSquared){spanSquared=distance;end=p;}
        }
        if(spanSquared<0.25)return false;
        double dx=end.x-origin.x,dy=end.y-origin.y,dz=end.z-origin.z;
        for(Point3 p:witnesses){
            double x=p.x-origin.x,y=p.y-origin.y,z=p.z-origin.z;
            double a=dy*z-dz*y,b=dz*x-dx*z,c=dx*y-dy*x;
            if(a*a+b*b+c*c>=0.15*0.15*spanSquared)return true;
        }
        return false;
    }

    // Fit the infinitesimal rotation of paired landmarks around their local
    // centroid. Centering removes translation and avoids a kilometre-scale
    // lever arm in the numerical fit. For the sub-degree acceptance gate
    // the small-angle approximation is sufficient; this is not a correction.
    static double overlapRotationRadians(List<Point3> saved,List<Point3> fresh,
            Map<Integer,Integer> observations,List<Integer> witnesses){
        double[] a=new double[3],b=new double[3];
        int n=0;
        for(int j:witnesses){
            Integer i=observations.get(j);
            if(i==null)continue;
            Point3 p=saved.get(j),q=fresh.get(i);
            a[0]+=p.x;a[1]+=p.y;a[2]+=p.z;
            b[0]+=q.x;b[1]+=q.y;b[2]+=q.z;n++;
        }
        if(n<3)return Double.NaN;
        for(int k=0;k<3;k++){a[k]/=n;b[k]/=n;}
        double[][] normal=new double[3][4];
        for(int j:witnesses){
            Integer i=observations.get(j);
            if(i==null)continue;
            Point3 p=saved.get(j),q=fresh.get(i);
            double[] v={p.x-a[0],p.y-a[1],p.z-a[2]};
            double[] d={q.x-b[0]-v[0],q.y-b[1]-v[1],q.z-b[2]-v[2]};
            double norm=v[0]*v[0]+v[1]*v[1]+v[2]*v[2];
            for(int row=0;row<3;row++)for(int col=0;col<3;col++)
                normal[row][col]+=(row==col?norm:0)-v[row]*v[col];
            normal[0][3]+=v[1]*d[2]-v[2]*d[1];
            normal[1][3]+=v[2]*d[0]-v[0]*d[2];
            normal[2][3]+=v[0]*d[1]-v[1]*d[0];
        }
        double scale=Math.max(normal[0][0],Math.max(normal[1][1],normal[2][2]));
        if(!Double.isFinite(scale)||scale<1e-8)return Double.NaN;
        for(int col=0;col<3;col++){
            int pivot=col;
            for(int row=col+1;row<3;row++)
                if(Math.abs(normal[row][col])>Math.abs(normal[pivot][col]))pivot=row;
            if(Math.abs(normal[pivot][col])<scale*1e-4)return Double.NaN;
            double[] tmp=normal[pivot];normal[pivot]=normal[col];normal[col]=tmp;
            double divisor=normal[col][col];
            for(int k=col;k<4;k++)normal[col][k]/=divisor;
            for(int row=0;row<3;row++)if(row!=col){
                double factor=normal[row][col];
                for(int k=col;k<4;k++)normal[row][k]-=factor*normal[col][k];
            }
        }
        double x=normal[0][3],y=normal[1][3],z=normal[2][3];
        return Math.sqrt(x*x+y*y+z*z);
    }

    // Detect coherent translation in an overlap even when every individual
    // pair passes the descriptor/position gate. This is a conservative drift
    // gate, not a global accuracy estimate or a pose-graph correction.
    static boolean overlapResidualAcceptable(List<Point3> saved,List<Point3> fresh,
            Map<Integer,Integer> observations,List<Integer> witnesses,boolean seed){
        double x=0,y=0,z=0,sum=0;
        int n=0;
        for(int j:witnesses){
            Integer observation=observations.get(j);
            if(observation==null)continue;
            Point3 a=saved.get(j),b=fresh.get(observation);
            double dx=b.x-a.x,dy=b.y-a.y,dz=b.z-a.z;
            x+=dx;y+=dy;z+=dz;sum+=dx*dx+dy*dy+dz*dz;n++;
        }
        if(n==0||!Double.isFinite(sum))return false;
        double bias=Math.sqrt(x*x+y*y+z*z)/n;
        double rms=Math.sqrt(sum/n);
        return bias<=(seed?0.02:0.01)&&rms<=(seed?0.035:0.018);
    }

    static Evidence verifyViews(List<Point3> saved,List<Point3> fresh,int[] matched,List<Integer> viewEnds,
                                int[] levels,int[] support){
        Evidence result=new Evidence(matched.length);
        int start=0;
        for(int view=0;view<viewEnds.size();view++){
            int end=viewEnds.get(view);
            Map<String,List<Integer>> zones=new HashMap<>();
            Map<Integer,Integer> observations=new HashMap<>();
            for(int i=start;i<end;i++){
                zones.computeIfAbsent(cell(fresh.get(i),4),k->new ArrayList<>()).add(i);
                if(matched[i]>=0){
                    // One observation per stored landmark: repeated samples of
                    // one point cannot outweigh the remaining spatial evidence.
                    observations.putIfAbsent(matched[i],i);
                }
            }
            for(List<Integer> zone:zones.values()){
                Point3 location=fresh.get(zone.get(0));
                java.util.Set<String> coverage=new java.util.HashSet<>();
                List<Point3> witnesses=new ArrayList<>();
                List<Integer> witnessIndices=new ArrayList<>();
                java.util.Set<String> distinct=new java.util.HashSet<>();
                // Try the shortest verified path first. A landmark from a previous
                // extension needs a second checkpoint before it may support the next one.
                java.util.SortedMap<Integer,List<Integer>> byLevel=new java.util.TreeMap<>();
                for(int j:observations.keySet()){
                    int level=levels[j];
                    if(level==UNKNOWN_LEVEL||(level>0&&support[j]<2)||!adjacent(location,saved.get(j)))continue;
                    byLevel.computeIfAbsent(level,k->new ArrayList<>()).add(j);
                }
                for(Map.Entry<Integer,List<Integer>> group:byLevel.entrySet()){
                    int parent=group.getKey();
                    for(int j:group.getValue()){
                        if(distinct.add(cell(saved.get(j),0.025))){
                            witnesses.add(saved.get(j));witnessIndices.add(j);
                        }
                        coverage.add(cell(saved.get(j),0.25));
                    }
                    if(distinct.size()<(parent==0?8:12)||coverage.size()<(parent==0?4:6))continue;
                    if(parent>0&&!spansSurface(witnesses))continue;
                    if(!overlapResidualAcceptable(saved,fresh,observations,witnessIndices,parent==0))continue;
                    double angular=overlapRotationRadians(saved,fresh,observations,witnessIndices);
                    // An unobservable rotation is not a verified long-route link.
                    if(parent>0&&!Double.isFinite(angular))continue;
                    if(Double.isFinite(angular)&&angular>Math.toRadians(parent==0?0.7:0.35))continue;
                    result.views.set(view);
                    for(int i:zone){
                        result.points.set(i);
                        result.levels[i]=parent+1;
                        int j=matched[i];
                        if(j>=0){
                            result.confirmed.add(j);
                            if(levels[j]>parent+1)result.shorterPaths.merge(j,parent+1,Math::min);
                        }
                    }
                    break;
                }
            }
            start=end;
        }
        return result;
    }
}
