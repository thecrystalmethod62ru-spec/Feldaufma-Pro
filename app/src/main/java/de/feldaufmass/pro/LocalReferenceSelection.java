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
    /** Aggregate diagnostics only; never consulted by the acceptance gate. */
    static final class OverlapDiagnostic {
        int nearRows, spatialObservations, matchedRows, maxUnique, maxWitnesses, maxCells;
        int strongMatches,conditionalMatches,ambiguousMatches,metricMismatch,weakMatches,duplicateMatches;
        int bestHamming=257;
        int noMatches, noEligible, tooFew, coverage, shape, residual, rotationUnknown, rotation;
        int unknownHistory, unconfirmed, nonAdjacent;
        double maxBias=Double.NaN,maxRms=Double.NaN,maxAngle=Double.NaN;
        private static double max(double old,double value){return !Double.isFinite(value)?old:
                Double.isNaN(old)?value:Math.max(old,value);}
        void residual(double bias,double rms){maxBias=max(maxBias,bias);maxRms=max(maxRms,rms);}
        void angular(double radians){maxAngle=max(maxAngle,Math.toDegrees(radians));}
        private static String value(double v,double scale){
            return Double.isFinite(v)?String.format(java.util.Locale.GERMANY,"%.2f",v*scale):"–";
        }
        String report(){
            return "Nahe Kartenmerkmale "+nearRows+" · räumlich passend "+spatialObservations
                    +" · Deskriptor-Treffer "+matchedRows+" (stark "+strongMatches+", relativ "+conditionalMatches
                    +") · bester Hamming "+(bestHamming==257?"–":Integer.toString(bestHamming))
                    +" · Deskriptorfilter: mehrdeutig "+ambiguousMatches+", räumlich falsch "+metricMismatch
                    +", zu schwach "+weakMatches+", Duplikate "+duplicateMatches
                    +" · max. eindeutige Treffer/Ansicht "+maxUnique
                    +" · max. zulässige Zeugen "+maxWitnesses+" · max. Abdeckungszellen "+maxCells
                    +" · Ausschluss (Zonen/Gruppen): keine Treffer "+noMatches+", keine zulässigen Zeugen "+noEligible
                    +", zu wenige Zeugen "+tooFew+", Abdeckung "+coverage+", Geometrie "+shape
                    +", Residuum "+residual+", Rotation unbekannt "+rotationUnknown+", Rotation "+rotation
                    +" · Zeugenfilter: Historie unbekannt "+unknownHistory+", unbestätigt "+unconfirmed
                    +", nicht benachbart "+nonAdjacent
                    +" · geprüfte Maxima: Versatz "+value(maxBias,100)+" cm, RMS "+value(maxRms,100)
                    +" cm, Rotation "+value(maxAngle,1)+"°";
        }
    }
    static final class Evidence {
        OverlapDiagnostic diagnostic=new OverlapDiagnostic();
        final java.util.BitSet points=new java.util.BitSet(), views=new java.util.BitSet();
        final java.util.Map<Integer,Integer> shorterPaths=new HashMap<>();
        final int[] levels;
        final LocalReferenceChainRisk[] risks;
        final Map<Integer,LocalReferenceChainRisk> riskImprovements=new HashMap<>();
        // Translation of newly observed landmarks only, in project metres.
        final double[] correction=new double[3];
        RigidCorrection rigid;
        Point3 correct(Point3 p){return rigid==null?translated(p,correction):rigid.apply(p);}
        float[] correctView(float[] p){
            if(rigid!=null)return rigid.applyView(p);
            float[] result=p.clone();for(int i=0;i<3;i++)result[i]+=(float)correction[i];return result;
        }
        Evidence(int count){levels=new int[count];risks=new LocalReferenceChainRisk[count];}
        final java.util.Set<Integer> confirmed=new java.util.HashSet<>();
    }

    static java.util.Set<String> neighborCells(List<Point3> points,double size){
        java.util.Set<String> cells=new java.util.HashSet<>();
        for(Point3 p:points){
            long x=(long)Math.floor(p.x/size),y=(long)Math.floor(p.y/size),z=(long)Math.floor(p.z/size);
            for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++)
                cells.add((x+dx)+":"+(y+dy)+":"+(z+dz));
        }
        return cells;
    }

    private static Evidence restoreIndices(Evidence evidence,List<Integer> original){
        java.util.Set<Integer> confirmed=new java.util.HashSet<>();
        for(int i:evidence.confirmed)confirmed.add(original.get(i));
        Map<Integer,Integer> paths=new HashMap<>();
        for(Map.Entry<Integer,Integer> e:evidence.shorterPaths.entrySet())paths.put(original.get(e.getKey()),e.getValue());
        Map<Integer,LocalReferenceChainRisk> risks=new HashMap<>();
        for(Map.Entry<Integer,LocalReferenceChainRisk> e:evidence.riskImprovements.entrySet())risks.put(original.get(e.getKey()),e.getValue());
        evidence.confirmed.clear();evidence.confirmed.addAll(confirmed);
        evidence.shorterPaths.clear();evidence.shorterPaths.putAll(paths);
        evidence.riskImprovements.clear();evidence.riskImprovements.putAll(risks);
        return evidence;
    }

    static Evidence overlapAgreement(LocalReferenceLandmarks seed, LocalReferenceLandmarks fresh,List<Integer> viewEnds){
        // Only cells touching a fresh observation can supply overlap evidence.
        // Preserve the original index order for tie-breaking and persistence.
        // A wider neighborhood supplies competing descriptors only. The
        // physical correspondence remains restricted to the original 2/4 cm.
        final double gridSize=0.15;
        java.util.Set<String> relevant=neighborCells(fresh.points,gridSize);
        List<Integer> original=new ArrayList<>();
        List<Point3> saved=new ArrayList<>();
        Map<String,List<Integer>> grid=new HashMap<>();
        int seedCount=0;
        for(int i=0;i<seed.points.size();i++){
            Point3 point=seed.points.get(i);
            String key=cell(point,gridSize);
            if(!relevant.contains(key))continue;
            grid.computeIfAbsent(key,k->new ArrayList<>()).add(saved.size());
            original.add(i);saved.add(point);
            if(i<seed.seedCount)seedCount++;
        }
        byte[] reference=new byte[32], observations=new byte[fresh.points.size()*32];
        fresh.descriptors.get(0,0,observations);
        // Read each native descriptor once, not once per candidate pair.
        byte[] packed=new byte[saved.size()*32];
        for(int i=0;i<saved.size();i++){
            seed.descriptors.get(original.get(i),0,reference);
            System.arraycopy(reference,0,packed,i*32,32);
        }
        int[] matched=new int[fresh.points.size()];
        java.util.Arrays.fill(matched,-1);
        int[] scores=new int[matched.length];
        double[] errors=new double[matched.length];
        OverlapDiagnostic matching=new OverlapDiagnostic();
        for(int i=0;i<fresh.points.size();i++){
            Point3 p=fresh.points.get(i);
            long x=(long)Math.floor(p.x/gridSize),y=(long)Math.floor(p.y/gridSize),z=(long)Math.floor(p.z/gridSize);
            LocalReferenceDescriptorMatch.Rank rank=new LocalReferenceDescriptorMatch.Rank();
            boolean spatial=false;
            for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)for(int dz=-1;dz<=1;dz++){
                List<Integer> near=grid.get((x+dx)+":"+(y+dy)+":"+(z+dz));
                if(near==null)continue;
                for(int j:near){
                    Point3 q=saved.get(j);
                    double a=q.x-p.x,b=q.y-p.y,c=q.z-p.z,dist=a*a+b*b+c*c;
                    double radius=LocalReferenceDescriptorMatch.COMPETITOR_RADIUS;
                    if(dist>radius*radius)continue;
                    double limit=j<seedCount?0.04:0.02;
                    boolean metric=dist<=limit*limit;
                    spatial|=metric;
                    int bits=LocalReferenceDescriptorMatch.hamming(packed,j*32,observations,i*32);
                    rank.offer(j,bits,metric,dist);
                }
            }
            if(!spatial)continue;
            matching.spatialObservations++;
            matching.bestHamming=Math.min(matching.bestHamming,rank.best);
            if(!rank.spatial){matching.metricMismatch++;continue;}
            if(rank.ambiguous()){matching.ambiguousMatches++;continue;}
            if(!rank.accepted()){matching.weakMatches++;continue;}
            matched[i]=rank.first;scores[i]=rank.best;errors[i]=rank.metresSquared;
        }
        // One observation per stored point per view. Select the most reliable
        // descriptor rather than the first cloud row encountered.
        int begin=0;
        for(int end:viewEnds){
            Map<Integer,Integer> bestPerReference=new HashMap<>();
            for(int i=begin;i<end;i++){
                int j=matched[i];if(j<0)continue;
                Integer previous=bestPerReference.get(j);
                if(previous==null){bestPerReference.put(j,i);continue;}
                if(scores[i]<scores[previous]||(scores[i]==scores[previous]&&errors[i]<errors[previous])){
                    matched[previous]=-1;bestPerReference.put(j,i);
                }else matched[i]=-1;
                matching.duplicateMatches++;
            }
            begin=end;
        }
        for(int i=0;i<matched.length;i++)if(matched[i]>=0){
            matching.matchedRows++;
            if(scores[i]<=LocalReferenceDescriptorMatch.STRICT)matching.strongMatches++;
            else matching.conditionalMatches++;
        }
        int count=saved.size();
        int[] levels=new int[count],support=new int[count];
        LocalReferenceChainRisk[] risks=new LocalReferenceChainRisk[count];
        for(int i=0;i<count;i++){int j=original.get(i);levels[i]=seed.anchorLevel(j);support[i]=seed.support(j);risks[i]=seed.chainRisk(j);}
        Evidence raw=verifyViews(saved,fresh.points,matched,viewEnds,levels,support,risks);
        raw.diagnostic.nearRows=count;
        raw.diagnostic.spatialObservations=matching.spatialObservations;
        raw.diagnostic.matchedRows=matching.matchedRows;
        raw.diagnostic.strongMatches=matching.strongMatches;
        raw.diagnostic.conditionalMatches=matching.conditionalMatches;
        raw.diagnostic.ambiguousMatches=matching.ambiguousMatches;
        raw.diagnostic.metricMismatch=matching.metricMismatch;
        raw.diagnostic.weakMatches=matching.weakMatches;
        raw.diagnostic.duplicateMatches=matching.duplicateMatches;
        raw.diagnostic.bestHamming=matching.bestHamming;
        RigidCorrection rigid=consistentRotation(saved,fresh.points,matched,viewEnds,levels,support,raw);
        if(rigid!=null){
            for(int i=0;i<fresh.viewpoints.size();i++)if(raw.views.get(i)){
                float[] p=fresh.viewpoints.get(i);
                if(!rigid.bounded(new Point3(p[0],p[1],p[2]))){rigid=null;break;}
            }
        }
        double[] correction=rigid==null?consistentTranslation(saved,fresh.points,matched,viewEnds,levels,support,raw):null;
        if(rigid==null&&correction==null)return restoreIndices(raw,original);
        List<Point3> corrected=new ArrayList<>(fresh.points.size());
        int[] checked=matched.clone();
        for(int i=0;i<fresh.points.size();i++){
            Point3 p=rigid==null?translated(fresh.points.get(i),correction):rigid.apply(fresh.points.get(i));
            corrected.add(p);
            int j=checked[i];
            if(j>=0){
                Point3 q=saved.get(j);
                double x=p.x-q.x,y=p.y-q.y,z=p.z-q.z;
                double limit=j<seedCount?0.04:0.02;
                if(x*x+y*y+z*z>limit*limit)checked[i]=-1;
            }
        }
        Evidence verified=verifyViews(saved,corrected,checked,viewEnds,levels,support,risks);
        // Corrections must not rescue a rejected zone, alter the accepted
        // witness set, or weaken any previously verified chain.
        if(!verified.points.equals(raw.points)||!verified.views.equals(raw.views)
                ||!verified.confirmed.equals(raw.confirmed)||!verified.shorterPaths.equals(raw.shorterPaths)
                ||!java.util.Arrays.equals(verified.levels,raw.levels))return restoreIndices(raw,original);
        // Existing landmarks are immutable: assess alternative links against
        // the original observations, not the adjusted geometry of new rows.
        verified.diagnostic=raw.diagnostic;
        verified.riskImprovements.clear();
        verified.riskImprovements.putAll(raw.riskImprovements);
        verified.rigid=rigid;
        if(correction!=null)System.arraycopy(correction,0,verified.correction,0,3);
        return restoreIndices(verified,original);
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
        Map<String,double[]> cellOffsets=new LinkedHashMap<>();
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
                    for(Map.Entry<Integer,Integer> pair:unique.entrySet()){
                        Point3 a=saved.get(pair.getKey()),b=fresh.get(pair.getValue());
                        double[] sum=cellOffsets.computeIfAbsent(cell(a,4),key->new double[4]);
                        sum[0]+=a.x-b.x;sum[1]+=a.y-b.y;sum[2]+=a.z-b.z;sum[3]++;
                    }
                }
            }
            start=end;
        }
        if(offsets.size()<2)return null;
        double[] result=new double[3];
        // Shared rigid translation minimizes the sum of squared cell residuals.
        // Equal cell weight keeps dense neighbouring cells from hiding a seam.
        for(double[] sum:cellOffsets.values()){
            for(int axis=0;axis<3;axis++){
                sum[axis]/=sum[3];
                result[axis]+=sum[axis]/cellOffsets.size();
            }
        }
        offsets.addAll(cellOffsets.values());
        double magnitude=Math.sqrt(result[0]*result[0]+result[1]*result[1]+result[2]*result[2]);
        if(!Double.isFinite(magnitude)||magnitude<0.002||magnitude>0.01)return null;
        for(double[] p:offsets){
            double x=p[0]-result[0],y=p[1]-result[1],z=p[2]-result[2];
            if(x*x+y*y+z*z>0.004*0.004)return null;
        }
        return result;
    }

    private static double norm(double[] v){return Math.sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2]);}
    static final class RigidCorrection {
        final Point3 pivot;
        final double[] shift,vector,q;
        RigidCorrection(Point3 pivot,double[] shift,double[] vector){
            this.pivot=pivot;this.shift=shift.clone();this.vector=vector.clone();
            double angle=norm(vector),factor=angle<1e-12?0.5:Math.sin(angle/2)/angle;
            q=new double[]{vector[0]*factor,vector[1]*factor,vector[2]*factor,Math.cos(angle/2)};
        }
        Point3 apply(Point3 p){
            double x=p.x-pivot.x,y=p.y-pivot.y,z=p.z-pivot.z;
            double tx=2*(q[1]*z-q[2]*y),ty=2*(q[2]*x-q[0]*z),tz=2*(q[0]*y-q[1]*x);
            return new Point3(pivot.x+shift[0]+x+q[3]*tx+q[1]*tz-q[2]*ty,
                pivot.y+shift[1]+y+q[3]*ty+q[2]*tx-q[0]*tz,
                pivot.z+shift[2]+z+q[3]*tz+q[0]*ty-q[1]*tx);
        }
        boolean bounded(Point3 p){
            Point3 a=apply(p);
            return norm(new double[]{a.x-p.x,a.y-p.y,a.z-p.z})<=0.02
                &&norm(new double[]{p.x-pivot.x,p.y-pivot.y,p.z-pivot.z})<=12;
        }
        float[] applyView(float[] p){
            Point3 a=apply(new Point3(p[0],p[1],p[2]));
            double x=p[3],y=p[4],z=p[5],w=p[6];
            double[] v={q[3]*x+q[0]*w+q[1]*z-q[2]*y,
                        q[3]*y-q[0]*z+q[1]*w+q[2]*x,
                        q[3]*z+q[0]*y-q[1]*x+q[2]*w,
                        q[3]*w-q[0]*x-q[1]*y-q[2]*z};
            double n=Math.sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2]+v[3]*v[3]);
            if(!Double.isFinite(n)||n<1e-8)throw new IllegalArgumentException("Invalid viewpoint rotation");
            return new float[]{(float)a.x,(float)a.y,(float)a.z,
                (float)(v[0]/n),(float)(v[1]/n),(float)(v[2]/n),(float)(v[3]/n)};
        }
    }
    // Fit each accepted view independently. Apply only a small common rigid
    // transform which improves every qualifying view, never rescues rejected
    // geometry, and stays bounded even at the edge of the newly captured area.
    static RigidCorrection consistentRotation(List<Point3> saved,List<Point3> fresh,int[] matched,
            List<Integer> viewEnds,int[] levels,int[] support,Evidence raw){
        List<RigidCorrection> fits=new ArrayList<>();
        List<Map<Integer,Integer>> pairs=new ArrayList<>();
        int start=0;
        for(int view=0;view<viewEnds.size();view++){
            int end=viewEnds.get(view);
            if(raw.views.get(view)){
                Map<Integer,Integer> unique=new LinkedHashMap<>();
                java.util.Set<String> fine=new java.util.HashSet<>(),coarse=new java.util.HashSet<>();
                List<Point3> witnesses=new ArrayList<>();
                for(int i=start;i<end;i++){
                    int j=matched[i];
                    if(j<0||!raw.points.get(i)||!raw.confirmed.contains(j)||support[j]<2
                            ||levels[j]==UNKNOWN_LEVEL||unique.containsKey(j))continue;
                    Point3 p=saved.get(j);
                    if(!fine.add(cell(p,0.025)))continue;
                    unique.put(j,i);coarse.add(cell(p,0.25));witnesses.add(p);
                }
                if(unique.size()<12||coarse.size()<6||!spansSurface(witnesses))return null;
                double[] vector=overlapRotationVector(saved,fresh,unique,new ArrayList<>(unique.keySet()));
                if(vector==null||norm(vector)>Math.toRadians(0.35))return null;
                double[] centroid=new double[3],shift=new double[3];
                for(Map.Entry<Integer,Integer> pair:unique.entrySet()){
                    Point3 a=saved.get(pair.getKey()),b=fresh.get(pair.getValue());
                    centroid[0]+=b.x;centroid[1]+=b.y;centroid[2]+=b.z;
                    shift[0]+=a.x-b.x;shift[1]+=a.y-b.y;shift[2]+=a.z-b.z;
                }
                for(int k=0;k<3;k++){
                    centroid[k]/=unique.size();shift[k]/=unique.size();vector[k]=-vector[k];
                }
                fits.add(new RigidCorrection(new Point3(centroid[0],centroid[1],centroid[2]),shift,vector));
                pairs.add(unique);
            }
            start=end;
        }
        if(fits.size()<2)return null;
        // Fit one rigid mapping to all accepted checkpoint observations. Repeated
        // sightings of the same saved witness have one vote in the joint fit.
        Map<Integer,double[]> means=new LinkedHashMap<>();
        for(Map<Integer,Integer> view:pairs){
            for(Map.Entry<Integer,Integer> pair:view.entrySet()){
                Point3 p=fresh.get(pair.getValue());
                double[] mean=means.computeIfAbsent(pair.getKey(),key->new double[4]);
                mean[3]++;
                mean[0]+=(p.x-mean[0])/mean[3];
                mean[1]+=(p.y-mean[1])/mean[3];
                mean[2]+=(p.z-mean[2])/mean[3];
            }
        }
        List<Point3> observations=new ArrayList<>(means.size());
        Map<Integer,Integer> indices=new LinkedHashMap<>();
        double[] center=new double[3],shift=new double[3];
        for(Map.Entry<Integer,double[]> entry:means.entrySet()){
            int id=entry.getKey();
            double[] mean=entry.getValue();
            Point3 observed=new Point3(mean[0],mean[1],mean[2]),control=saved.get(id);
            indices.put(id,observations.size());observations.add(observed);
            for(int axis=0;axis<3;axis++)center[axis]+=(mean[axis]-center[axis])/observations.size();
            shift[0]+=(control.x-observed.x)/means.size();
            shift[1]+=(control.y-observed.y)/means.size();
            shift[2]+=(control.z-observed.z)/means.size();
        }
        double[] vector=overlapRotationVector(saved,observations,indices,new ArrayList<>(indices.keySet()));
        if(vector==null)return null;
        for(int k=0;k<3;k++)vector[k]=-vector[k];
        Point3 pivot=new Point3(center[0],center[1],center[2]);
        if(norm(vector)<Math.toRadians(0.05)||norm(vector)>Math.toRadians(0.35)||norm(shift)>0.01)return null;
        RigidCorrection result=new RigidCorrection(pivot,shift,vector);
        for(int i=0;i<fits.size();i++){
            RigidCorrection fit=fits.get(i);
            if(!fit.bounded(pivot))return null;
            if(norm(new double[]{fit.vector[0]-vector[0],fit.vector[1]-vector[1],fit.vector[2]-vector[2]})>Math.toRadians(0.08))return null;
            Point3 a=fit.apply(pivot),b=result.apply(pivot);
            if(norm(new double[]{a.x-b.x,a.y-b.y,a.z-b.z})>0.004)return null;
            double before=0,after=0;
            for(Map.Entry<Integer,Integer> pair:pairs.get(i).entrySet()){
                Point3 p=saved.get(pair.getKey()),q=fresh.get(pair.getValue()),c=result.apply(q);
                double d=norm(new double[]{p.x-q.x,p.y-q.y,p.z-q.z});
                double e=norm(new double[]{p.x-c.x,p.y-c.y,p.z-c.z});
                before+=d*d;after+=e*e;
            }
            if(!Double.isFinite(after)||after>=before*0.8||after/pairs.get(i).size()>0.008*0.008)return null;
        }
        for(int i=raw.points.nextSetBit(0);i>=0;i=raw.points.nextSetBit(i+1))
            if(!result.bounded(fresh.get(i)))return null;
        return result;
    }

    static boolean adjacent(Point3 a,Point3 b){
        return Math.abs(Math.floor(a.x/4)-Math.floor(b.x/4))<=1
            && Math.abs(Math.floor(a.y/4)-Math.floor(b.y/4))<=1
            && Math.abs(Math.floor(a.z/4)-Math.floor(b.z/4))<=1;
    }

    // A long straight edge can supply many matches but weak rotational control.
    static boolean spansSurface(List<Point3> witnesses){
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
        double[] vector=overlapRotationVector(saved,fresh,observations,witnesses);
        return vector==null?Double.NaN:norm(vector);
    }
    private static double[] overlapRotationVector(List<Point3> saved,List<Point3> fresh,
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
        if(n<3)return null;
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
        if(!Double.isFinite(scale)||scale<1e-8)return null;
        for(int col=0;col<3;col++){
            int pivot=col;
            for(int row=col+1;row<3;row++)
                if(Math.abs(normal[row][col])>Math.abs(normal[pivot][col]))pivot=row;
            if(Math.abs(normal[pivot][col])<scale*1e-4)return null;
            double[] tmp=normal[pivot];normal[pivot]=normal[col];normal[col]=tmp;
            double divisor=normal[col][col];
            for(int k=col;k<4;k++)normal[col][k]/=divisor;
            for(int row=0;row<3;row++)if(row!=col){
                double factor=normal[row][col];
                for(int k=col;k<4;k++)normal[row][k]-=factor*normal[col][k];
            }
        }
        double[] result={normal[0][3],normal[1][3],normal[2][3]};
        return Double.isFinite(norm(result))?result:null;
    }

    // Detect coherent translation in an overlap even when every individual
    // pair passes the descriptor/position gate. This is a conservative drift
    // gate, not a global accuracy estimate or a pose-graph correction.
    static boolean overlapResidualAcceptable(List<Point3> saved,List<Point3> fresh,
            Map<Integer,Integer> observations,List<Integer> witnesses,boolean seed){
        return overlapResidualAcceptable(saved,fresh,observations,witnesses,seed,null);
    }
    private static boolean overlapResidualAcceptable(List<Point3> saved,List<Point3> fresh,
            Map<Integer,Integer> observations,List<Integer> witnesses,boolean seed,OverlapDiagnostic diagnostic){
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
        if(diagnostic!=null)diagnostic.residual(bias,rms);
        return bias<=(seed?0.02:0.01)&&rms<=(seed?0.035:0.018);
    }

    static Evidence verifyViews(List<Point3> saved,List<Point3> fresh,int[] matched,List<Integer> viewEnds,
                                int[] levels,int[] support){
        return verifyViews(saved,fresh,matched,viewEnds,levels,support,null);
    }

    static Evidence verifyViews(List<Point3> saved,List<Point3> fresh,int[] matched,List<Integer> viewEnds,
                                int[] levels,int[] support,LocalReferenceChainRisk[] priorRisks){
        Evidence result=new Evidence(matched.length);
        // Keep separate votes per capture view. A repeated descriptor or
        // another zone in the same frame cannot count as a second check.
        Map<Integer,Map<Integer,LocalReferenceChainRisk>> riskVotes=new HashMap<>();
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
            result.diagnostic.maxUnique=Math.max(result.diagnostic.maxUnique,observations.size());
            for(List<Integer> zone:zones.values()){
                if(observations.isEmpty())result.diagnostic.noMatches++;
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
                    if(level==UNKNOWN_LEVEL){result.diagnostic.unknownHistory++;continue;}
                    if(level>0&&support[j]<2){result.diagnostic.unconfirmed++;continue;}
                    if(!adjacent(location,saved.get(j))){result.diagnostic.nonAdjacent++;continue;}
                    byLevel.computeIfAbsent(level,k->new ArrayList<>()).add(j);
                }
                if(!observations.isEmpty()&&byLevel.isEmpty())result.diagnostic.noEligible++;
                for(Map.Entry<Integer,List<Integer>> group:byLevel.entrySet()){
                    int parent=group.getKey();
                    for(int j:group.getValue()){
                        if(distinct.add(cell(saved.get(j),0.025))){
                            witnesses.add(saved.get(j));witnessIndices.add(j);
                        }
                        coverage.add(cell(saved.get(j),0.25));
                    }
                    result.diagnostic.maxWitnesses=Math.max(result.diagnostic.maxWitnesses,distinct.size());
                    result.diagnostic.maxCells=Math.max(result.diagnostic.maxCells,coverage.size());
                    if(distinct.size()<(parent==0?8:12)){result.diagnostic.tooFew++;continue;}
                    if(coverage.size()<(parent==0?4:6)){result.diagnostic.coverage++;continue;}
                    if(parent>0&&!spansSurface(witnesses)){result.diagnostic.shape++;continue;}
                    if(!overlapResidualAcceptable(saved,fresh,observations,witnessIndices,parent==0,result.diagnostic)){
                        result.diagnostic.residual++;continue;
                    }
                    double angular=overlapRotationRadians(saved,fresh,observations,witnessIndices);
                    result.diagnostic.angular(angular);
                    // An unobservable rotation is not a verified long-route link.
                    if(parent>0&&!Double.isFinite(angular)){result.diagnostic.rotationUnknown++;continue;}
                    if(Double.isFinite(angular)&&angular>Math.toRadians(parent==0?0.7:0.35)){result.diagnostic.rotation++;continue;}
                    LocalReferenceChainRisk prior=LocalReferenceChainRisk.SEED;
                    double rms=0,cx=0,cy=0,cz=0;
                    for(int j:witnessIndices){
                        Point3 p=saved.get(j),q=fresh.get(observations.get(j));
                        double dx=p.x-q.x,dy=p.y-q.y,dz=p.z-q.z;
                        rms+=dx*dx+dy*dy+dz*dz;
                        cx+=p.x;cy+=p.y;cz+=p.z;
                        LocalReferenceChainRisk risk=priorRisks==null?
                                (levels[j]==0?LocalReferenceChainRisk.SEED:LocalReferenceChainRisk.UNKNOWN):priorRisks[j];
                        prior=LocalReferenceChainRisk.worst(prior,risk);
                    }
                    int witnessesCount=witnessIndices.size();
                    rms=Math.sqrt(rms/witnessesCount);
                    cx/=witnessesCount;cy/=witnessesCount;cz/=witnessesCount;
                    result.views.set(view);
                    for(int i:zone){
                        Point3 p=fresh.get(i);
                        double dx=p.x-cx,dy=p.y-cy,dz=p.z-cz;
                        result.risks[i]=prior.extend(rms,angular,Math.sqrt(dx*dx+dy*dy+dz*dz));
                        result.points.set(i);
                        result.levels[i]=parent+1;
                        int j=matched[i];
                        if(j>=0){
                            result.confirmed.add(j);
                            if(levels[j]>parent+1)result.shorterPaths.merge(j,parent+1,Math::min);
                            if(priorRisks!=null&&levels[j]>parent&&parent!=UNKNOWN_LEVEL
                                    &&!witnessIndices.contains(j)&&witnessesCount>=12&&coverage.size()>=6
                                    &&spansSurface(witnesses)&&Double.isFinite(angular)&&prior.known()){
                                Point3 old=saved.get(j);
                                double ex=old.x-p.x,ey=old.y-p.y,ez=old.z-p.z;
                                double residual=Math.sqrt(ex*ex+ey*ey+ez*ez);
                                double lx=old.x-cx,ly=old.y-cy,lz=old.z-cz;
                                if(residual<=0.01){
                                    LocalReferenceChainRisk candidate=prior.extend(rms+residual,angular,
                                        Math.sqrt(lx*lx+ly*ly+lz*lz));
                                    if(candidate.betterThan(priorRisks[j])){
                                        riskVotes.computeIfAbsent(j,k->new HashMap<>())
                                            .merge(view,candidate,LocalReferenceChainRisk::worst);
                                    }
                                }
                            }
                        }
                    }
                    break;
                }
            }
            start=end;
        }
        for(Map.Entry<Integer,Map<Integer,LocalReferenceChainRisk>> entry:riskVotes.entrySet()){
            if(entry.getValue().size()<2)continue;
            LocalReferenceChainRisk candidate=LocalReferenceChainRisk.SEED;
            for(LocalReferenceChainRisk vote:entry.getValue().values())
                candidate=LocalReferenceChainRisk.worst(candidate,vote);
            if(candidate.betterThan(priorRisks[entry.getKey()]))
                result.riskImprovements.put(entry.getKey(),candidate);
        }
        return result;
    }
}
