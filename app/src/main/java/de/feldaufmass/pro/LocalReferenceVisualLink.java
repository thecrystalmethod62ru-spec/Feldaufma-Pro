package de.feldaufmass.pro;

import java.util.*;
import org.opencv.core.*;
import org.opencv.calib3d.Calib3d;

/** Full-image 3D/2D fallback for extension, not a second pose source for
 * rendering. Never changes the existing map or the live workspace pose. */
final class LocalReferenceVisualLink {
    private static final int MAX_SOLVES=6,MAX_REFERENCE_ROWS=3000;
    // Detached descriptors, pixels and intrinsics only. No raw image or
    // native Mat survives capture; lifetime follows the bounded pending views.
    static final class ImageEvidence {
        final byte[] descriptors;
        final List<Point> pixels;
        final double[] intrinsics=new double[9];
        final int[] metricPixels;
        ImageEvidence(LocalReferenceFeatures.Sample sample,List<Integer> source,int count){
            descriptors=new byte[sample.descriptors.rows()*32];
            sample.descriptors.get(0,0,descriptors);
            pixels=new ArrayList<>(sample.pixels);
            sample.intrinsics.get(0,0,intrinsics);
            metricPixels=new int[count];Arrays.fill(metricPixels,-1);
            for(int i=0;i<count&&i<source.size();i++)metricPixels[i]=source.get(i);
        }
    }

    /** Independent camera pose comparison in the canonical project frame.
     * OpenCV axes: right/down/forward. ARCore: right/up/backward. */
    static final class Agreement {
        final double[] arPosition,visualPosition,relative;
        final double translation,angle;
        Agreement(float[] ar,double[] worldToCv,double[] t){
            arPosition=new double[]{ar[0],ar[1],ar[2]};
            visualPosition=new double[3];
            double[] v=new double[9];
            for(int i=0;i<3;i++)for(int j=0;j<3;j++){
                visualPosition[i]-=worldToCv[j*3+i]*t[j];
                v[i*3+j]=worldToCv[j*3+i]*(j==0?1:-1);
            }
            double x=ar[3],y=ar[4],z=ar[5],w=ar[6];
            double norm=Math.sqrt(x*x+y*y+z*z+w*w);
            if(!(norm>0)||!Double.isFinite(norm))throw new IllegalArgumentException("Invalid capture rotation");
            x/=norm;y/=norm;z/=norm;w/=norm;
            double[] a={1-2*(y*y+z*z),2*(x*y-z*w),2*(x*z+y*w),
                    2*(x*y+z*w),1-2*(x*x+z*z),2*(y*z-x*w),
                    2*(x*z-y*w),2*(y*z+x*w),1-2*(x*x+y*y)};
            relative=new double[9];
            for(int i=0;i<3;i++)for(int j=0;j<3;j++)
                for(int k=0;k<3;k++)relative[i*3+j]+=v[i*3+k]*a[j*3+k];
            angle=Math.acos(Math.max(-1,Math.min(1,(relative[0]+relative[4]+relative[8]-1)/2)));
            translation=distance(arPosition,visualPosition);
        }
        boolean cameraAcceptable(boolean seed){
            return Double.isFinite(translation)&&Double.isFinite(angle)
                &&translation<=(seed?.02:.01)&&angle<=Math.toRadians(seed?.7:.35);
        }
        double[] delta(Point3 p){
            double[] local={p.x-arPosition[0],p.y-arPosition[1],p.z-arPosition[2]};
            double[] d=new double[3];
            for(int i=0;i<3;i++){
                d[i]=visualPosition[i]-arPosition[i]-local[i];
                for(int j=0;j<3;j++)d[i]+=relative[i*3+j]*local[j];
            }
            return d;
        }
        double shift(Point3 p){double[] d=delta(p);return Math.sqrt(d[0]*d[0]+d[1]*d[1]+d[2]*d[2]);}
        boolean pointAcceptable(Point3 p,boolean seed){
            double d=shift(p);return Double.isFinite(d)&&d<=(seed?.035:.018);
        }
    }
    static double distance(double[] a,double[] b){
        double x=a[0]-b[0],y=a[1]-b[1],z=a[2]-b[2];return Math.sqrt(x*x+y*y+z*z);
    }
    static double distance(Point3 a,Point3 b){
        double x=a.x-b.x,y=a.y-b.y,z=a.z-b.z;return Math.sqrt(x*x+y*y+z*z);
    }
    static boolean independent(float[] a,float[] b,Set<Integer> first,Set<Integer> second){
        double x=(double)a[0]-b[0],y=(double)a[1]-b[1],z=(double)a[2]-b[2];
        if(!(x*x+y*y+z*z>=.12*.12))return false;
        int shared=0;for(int id:first)if(second.contains(id)&&++shared>=4)return true;
        return false;
    }
    static boolean eligible(int level,int support){
        return level!=LocalReferenceSelection.UNKNOWN_LEVEL&&(level==0||support>=2);
    }
    private static final class Zone {
        final int view,level;
        final String key;
        final Set<Integer> witnesses;
        final BitSet rows=new BitSet();
        final Set<Integer> metricConfirmations=new HashSet<>();
        final LocalReferenceChainRisk prior;
        final Point3 center;
        final double rms,angle;
        Zone(int view,int level,String key,Set<Integer> witnesses,LocalReferenceChainRisk prior,
                Point3 center,double rms,double angle){
            this.view=view;this.level=level;this.key=key;this.witnesses=witnesses;
            this.prior=prior;this.center=center;this.rms=rms;this.angle=angle;
        }
    }
    static final class Outcome {
        final LocalReferenceSelection.Evidence evidence;
        final String report;
        Outcome(LocalReferenceSelection.Evidence evidence,String report){this.evidence=evidence;this.report=report;}
    }
    private static final class Stats {
        int solves,poseOK,metricRejected,zones,maxMatches,maxInliers,pairs;
        double maxShift=Double.NaN,maxAngle=Double.NaN;
        String last="–";
        void pose(Agreement a){
            if(Double.isFinite(a.translation))maxShift=Double.isNaN(maxShift)?a.translation:Math.max(maxShift,a.translation);
            if(Double.isFinite(a.angle))maxAngle=Double.isNaN(maxAngle)?a.angle:Math.max(maxAngle,a.angle);
        }
        String report(){
            return String.format(Locale.GERMANY,
                    "Vollbild-PnP: %d Versuche, %d gültige Posen, max. %d Treffer/%d Inlier, %d metrisch verworfen, %d Zonen, %d unabhängige Verknüpfungen · Kameraabweichung max. %.2f cm / %.2f° · letzter Befund: %s",
                    solves,poseOK,maxMatches,maxInliers,metricRejected,zones,pairs,maxShift*100,Math.toDegrees(maxAngle),last);
        }
    }

    static Outcome verify(LocalReferenceLandmarks saved,LocalReferenceLandmarks fresh,
                          List<Integer> ends,List<ImageEvidence> images){
        LocalReferenceSelection.Evidence result=new LocalReferenceSelection.Evidence(fresh.points.size());
        Stats stats=new Stats();
        if(images.size()!=ends.size()||fresh.viewpoints.size()!=ends.size()||saved.points.size()<12)
            return new Outcome(result,stats.report());
        List<Zone> candidates=new ArrayList<>();
        // Bound native work per checkpoint; new views continuously advance
        // this window. The ordinary metric path still checks the entire buffer.
        int first=Math.max(0,ends.size()-MAX_SOLVES);
        for(int view=first;view<ends.size();view++){
            int begin=view==0?0:ends.get(view-1),end=ends.get(view);
            ImageEvidence image=images.get(view);
            if(image.pixels.size()<12||image.descriptors.length!=image.pixels.size()*32)continue;
            float[] ar=fresh.viewpoints.get(view);
            List<Integer> reference=LocalReferenceRecovery.nearbyIndices(saved.points,
                    new double[]{ar[0],ar[1],ar[2]},8);
            if(reference.size()<12)continue;
            if(reference.size()>MAX_REFERENCE_ROWS)reference=new ArrayList<>(reference.subList(0,MAX_REFERENCE_ROWS));
            try{
                solveView(saved,fresh,view,begin,end,ar,image,reference,candidates,stats);
            }catch(RuntimeException failure){
                // Optional fallback cannot weaken or replace a failed metric gate.
                stats.last="PnP-Prüfung fehlgeschlagen: "+failure.getClass().getSimpleName();
            }
        }
        stats.zones=candidates.size();
        BitSet verifiedZones=new BitSet(candidates.size());
        for(int i=0;i<candidates.size();i++)for(int j=i+1;j<candidates.size();j++){
            Zone a=candidates.get(i),b=candidates.get(j);
            if(a.view==b.view||!a.key.equals(b.key))continue;
            if(independent(fresh.viewpoints.get(a.view),fresh.viewpoints.get(b.view),a.witnesses,b.witnesses)){
                verifiedZones.set(i);verifiedZones.set(j);stats.pairs++;
            }
        }
        for(int i=verifiedZones.nextSetBit(0);i>=0;i=verifiedZones.nextSetBit(i+1)){
            Zone z=candidates.get(i);
            result.views.set(z.view);
            result.confirmed.addAll(z.metricConfirmations);
            for(int k=z.rows.nextSetBit(0);k>=0;k=z.rows.nextSetBit(k+1)){
                Point3 p=fresh.points.get(k);
                result.points.set(k);result.levels[k]=z.level+1;
                // Pose disagreement is a heuristic relative-frame check,
                // not an independently calibrated absolute survey accuracy.
                result.risks[k]=z.prior.extend(z.rms,z.angle,distance(p,z.center));
            }
        }
        return new Outcome(result,stats.report());
    }

    private static void solveView(LocalReferenceLandmarks saved,LocalReferenceLandmarks fresh,int view,
                                  int begin,int end,float[] ar,ImageEvidence image,List<Integer> reference,
                                  List<Zone> out,Stats stats){
        Mat refs=new Mat(reference.size(),32,CvType.CV_8UC1);
        Mat current=new Mat(image.pixels.size(),32,CvType.CV_8UC1);
        Mat k=new Mat(3,3,CvType.CV_64F),rv=new Mat(3,1,CvType.CV_64F),rotation=new Mat();
        try{
            byte[] row=new byte[32];List<Point3> points=new ArrayList<>();
            for(int i=0;i<reference.size();i++){
                int id=reference.get(i);saved.descriptors.get(id,0,row);refs.put(i,0,row);points.add(saved.points.get(id));
            }
            current.put(0,0,image.descriptors);k.put(0,0,image.intrinsics);
            stats.solves++;
            LocalReferenceExperiment.Result pose=LocalReferenceExperiment.solve(refs,points,current,image.pixels,k,null,
                    i->{int id=reference.get(i);return eligible(saved.anchorLevel(id),saved.support(id));});
            stats.maxMatches=Math.max(stats.maxMatches,LocalReferenceExperiment.guideMatches());
            if(pose==null){stats.last=LocalReferenceExperiment.diagnostic();return;}
            stats.maxInliers=Math.max(stats.maxInliers,pose.inliers);
            // Do not admit weak recovery candidates into the extension map.
            double normalizedRms=pose.rmsPixels/LocalReferenceExperiment.reprojectionScale(image.intrinsics[0],image.intrinsics[4]);
            if(pose.inliers<12||pose.inliers*2<pose.matches||!Double.isFinite(normalizedRms)||normalizedRms>2.5){
                stats.last="PnP-Evidenz zu schwach · "+pose.inliers+"/"+pose.matches+" · RMS normiert "+normalizedRms+" px";return;
            }
            stats.poseOK++;
            rv.put(0,0,pose.rotationVector);Calib3d.Rodrigues(rv,rotation);
            double[] r=new double[9];rotation.get(0,0,r);
            Agreement agreement=new Agreement(ar,r,pose.translation);stats.pose(agreement);
            if(!agreement.cameraAcceptable(true)){stats.metricRejected++;stats.last="PnP/ARCore Kameraabweichung";return;}
            Map<Integer,Integer> inliers=new HashMap<>();
            for(int i=0;i<pose.inlierReferenceRows.length;i++)
                inliers.put(reference.get(pose.inlierReferenceRows[i]),pose.inlierImageRows[i]);
            Map<String,List<Integer>> zones=new LinkedHashMap<>();
            for(int i=begin;i<end;i++)
                zones.computeIfAbsent(LocalReferenceSelection.cell(fresh.points.get(i),4),x->new ArrayList<>()).add(i);
            int before=out.size();
            for(Map.Entry<String,List<Integer>> zone:zones.entrySet()){
                Point3 location=fresh.points.get(zone.getValue().get(0));
                SortedMap<Integer,List<Integer>> groups=new TreeMap<>();
                for(int id:inliers.keySet()){
                    Point3 p=saved.points.get(id);
                    if(LocalReferenceSelection.adjacent(location,p))
                        groups.computeIfAbsent(saved.anchorLevel(id),x->new ArrayList<>()).add(id);
                }
                List<Integer> ids=new ArrayList<>();List<Point3> witnesses=new ArrayList<>();
                Set<String> fine=new HashSet<>(),coarse=new HashSet<>();
                for(Map.Entry<Integer,List<Integer>> group:groups.entrySet()){
                    int level=group.getKey();
                    for(int id:group.getValue()){
                        Point3 p=saved.points.get(id);
                        if(fine.add(LocalReferenceSelection.cell(p,.025))){ids.add(id);witnesses.add(p);}
                        coarse.add(LocalReferenceSelection.cell(p,.25));
                    }
                    boolean seed=level==0;
                    if(ids.size()<12||coarse.size()<(seed?4:6)||!LocalReferenceSelection.spansSurface(witnesses)
                            ||!agreement.cameraAcceptable(seed))continue;
                    double dx=0,dy=0,dz=0,sum=0,cx=0,cy=0,cz=0;
                    boolean bounded=true;
                    LocalReferenceChainRisk prior=LocalReferenceChainRisk.SEED;
                    for(int id:ids){
                        Point3 p=saved.points.get(id);double[] d=agreement.delta(p);
                        double squared=d[0]*d[0]+d[1]*d[1]+d[2]*d[2];
                        double limit=saved.anchorLevel(id)==0?.04:.02;
                        if(!Double.isFinite(squared)||squared>limit*limit){bounded=false;break;}
                        dx+=d[0];dy+=d[1];dz+=d[2];sum+=squared;
                        cx+=p.x;cy+=p.y;cz+=p.z;prior=LocalReferenceChainRisk.worst(prior,saved.chainRisk(id));
                    }
                    if(!bounded)continue;
                    int n=ids.size();double rms=Math.sqrt(sum/n),bias=Math.sqrt(dx*dx+dy*dy+dz*dz)/n;
                    if(bias>(seed?.02:.01)||rms>(seed?.035:.018))continue;
                    Zone accepted=new Zone(view,level,zone.getKey(),new HashSet<>(ids),prior,
                            new Point3(cx/n,cy/n,cz/n),Math.max(rms,agreement.translation),agreement.angle);
                    for(int i:zone.getValue())if(agreement.pointAcceptable(fresh.points.get(i),seed))accepted.rows.set(i);
                    if(accepted.rows.isEmpty())continue;
                    // Support votes still require a real, independent sampled
                    // 3D coordinate at the precise RANSAC image keypoint.
                    for(int id:ids){
                        int pixel=inliers.get(id);
                        for(int i=begin;i<end;i++)if(accepted.rows.get(i)&&image.metricPixels[i-begin]==pixel
                                &&distance(saved.points.get(id),fresh.points.get(i))<=(saved.anchorLevel(id)==0?.04:.02)){
                            accepted.metricConfirmations.add(id);break;
                        }
                    }
                    out.add(accepted);break;
                }
            }
            if(out.size()==before){stats.metricRejected++;stats.last="PnP-Zone: metrische/Verteilungsprüfung nicht erfüllt";}
            else stats.last="PnP-Zone gültig – zweite unabhängige Ansicht erforderlich";
        }finally{refs.release();current.release();k.release();rv.release();rotation.release();}
    }
}
