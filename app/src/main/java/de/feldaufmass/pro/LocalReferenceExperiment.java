package de.feldaufmass.pro;

import org.opencv.core.*;
import org.opencv.calib3d.Calib3d;
import org.opencv.features2d.DescriptorMatcher;
import java.util.ArrayList;
import java.util.List;

/** Experimental offline 3D-to-2D pose solver. Coordinates are metric project coordinates.
 * Not connected to production AR until independently validated. */
final class LocalReferenceExperiment {
    private static final ThreadLocal<String> diagnostic = new ThreadLocal<>();
    static String diagnostic(){return diagnostic.get();}
    private static final ThreadLocal<Integer> guideMatches=new ThreadLocal<>();
    static int guideMatches(){Integer value=guideMatches.get();return value==null?0:value;}
    private static Result reject(String reason){diagnostic.set(reason);return null;}
    // The original solver's tolerance was calibrated at fx/fy ~438 px.
    // Preserve its angular error budget, not its literal pixel count.
    static double reprojectionScale(double fx,double fy){
        double focal=Math.min(fx,fy);
        if(!Double.isFinite(focal)||focal<=0)return 1;
        return Math.max(1,Math.min(3,focal/438.0));
    }
    static final class Result {
        final double[] rotationVector, translation;
        final int inliers, matches;
        final double rmsPixels;
        final int[] inlierReferenceRows,inlierImageRows;
        final ArSceneMotionEvidence.Result sceneEvidence;
        Result(double[] r,double[] t,int n,int matches,double rms){
            this(r,t,n,matches,rms,new int[0],new int[0]);
        }
        Result(double[] r,double[] t,int n,int matches,double rms,int[] reference,int[] image){
            this(r,t,n,matches,rms,reference,image,new ArSceneMotionEvidence.Result(0,0));
        }
        Result(double[] r,double[] t,int n,int matches,double rms,int[] reference,int[] image,ArSceneMotionEvidence.Result sceneEvidence){
            rotationVector=r;translation=t;inliers=n;this.matches=matches;rmsPixels=rms;
            inlierReferenceRows=reference;inlierImageRows=image;this.sceneEvidence=sceneEvidence;
        }
    }

    // Shadow check: fit two disjoint spatial groups without using the
    // production pose as an initial guess. Shared map bias remains possible.
    private static double coordinate(Point3 p,int axis){return axis==0?p.x:axis==1?p.y:p.z;}
    private static double[] groupCamera(List<Point3> xyz,List<Point> uv,Mat intrinsics,
                                       MatOfDouble distortion,double fx,double fy,double pixelScale){
        double minX=Double.POSITIVE_INFINITY,minY=minX,maxX=Double.NEGATIVE_INFINITY,maxY=maxX;
        for(Point p:uv){minX=Math.min(minX,p.x);minY=Math.min(minY,p.y);
            maxX=Math.max(maxX,p.x);maxY=Math.max(maxY,p.y);}
        if(xyz.size()<12||maxX-minX<.12*fx||maxY-minY<.12*fy)return null;
        MatOfPoint3f world=new MatOfPoint3f();
        MatOfPoint2f image=new MatOfPoint2f(),projected=new MatOfPoint2f();
        Mat r=new Mat(),t=new Mat(),rotation=new Mat();
        try{
            world.fromList(xyz);image.fromList(uv);
            if(!Calib3d.solvePnP(world,image,intrinsics,distortion,r,t,false,Calib3d.SOLVEPNP_EPNP)
                ||!Calib3d.solvePnP(world,image,intrinsics,distortion,r,t,true,Calib3d.SOLVEPNP_ITERATIVE))return null;
            Calib3d.Rodrigues(r,rotation);
            double[] matrix=new double[9],translation=new double[3],camera=new double[3];
            rotation.get(0,0,matrix);t.get(0,0,translation);
            for(Point3 p:xyz){
                double depth=matrix[6]*p.x+matrix[7]*p.y+matrix[8]*p.z+translation[2];
                if(!Double.isFinite(depth)||depth<=.05)return null;
            }
            Calib3d.projectPoints(world,r,t,intrinsics,distortion,projected);
            Point[] pixels=projected.toArray();double sum=0;
            for(int i=0;i<uv.size();i++){
                double dx=pixels[i].x-uv.get(i).x,dy=pixels[i].y-uv.get(i).y;
                sum+=dx*dx+dy*dy;
            }
            if(!Double.isFinite(sum)||Math.sqrt(sum/uv.size())>2.5*pixelScale)return null;
            for(int i=0;i<3;i++){
                for(int j=0;j<3;j++)camera[i]-=matrix[3*j+i]*translation[j];
                if(!Double.isFinite(camera[i]))return null;
            }
            return camera;
        }finally{world.release();image.release();projected.release();r.release();t.release();rotation.release();}
    }
    private static String spatialShadow(List<Point3> xyz,List<Point> uv,Mat inliers,Mat intrinsics,
                                        MatOfDouble distortion,double fx,double fy,double pixelScale){
        if(inliers.rows()<24)return "Raumgruppen: zu wenige Inlier";
        try{
            List<Integer> indices=new ArrayList<>();
            double[] lo={Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY,Double.POSITIVE_INFINITY};
            double[] hi={Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY,Double.NEGATIVE_INFINITY};
            for(int i=0;i<inliers.rows();i++){
                int k=(int)inliers.get(i,0)[0];indices.add(k);
                for(int a=0;a<3;a++){double v=coordinate(xyz.get(k),a);lo[a]=Math.min(lo[a],v);hi[a]=Math.max(hi[a],v);}
            }
            int axis=0;for(int a=1;a<3;a++)if(hi[a]-lo[a]>hi[axis]-lo[axis])axis=a;
            if(hi[axis]-lo[axis]<.50)return "Raumgruppen: zu geringe Ausdehnung";
            final int splitAxis=axis;
            indices.sort(java.util.Comparator.comparingDouble(k->coordinate(xyz.get(k),splitAxis)));
            int split=-1,balance=Integer.MAX_VALUE;
            for(int i=12;i<=indices.size()-12;i++){
                double a=coordinate(xyz.get(indices.get(i-1)),axis),b=coordinate(xyz.get(indices.get(i)),axis);
                if(b-a<.025)continue;
                int score=Math.abs(indices.size()-2*i);
                if(score<balance){balance=score;split=i;}
            }
            if(split<0)return "Raumgruppen: keine getrennten Gruppen";
            List<Point3> a=new ArrayList<>(),b=new ArrayList<>();
            List<Point> pa=new ArrayList<>(),pb=new ArrayList<>();
            for(int i=0;i<indices.size();i++){
                int k=indices.get(i);
                (i<split?a:b).add(xyz.get(k));(i<split?pa:pb).add(uv.get(k));
            }
            double[] ca=groupCamera(a,pa,intrinsics,distortion,fx,fy,pixelScale);
            double[] cb=groupCamera(b,pb,intrinsics,distortion,fx,fy,pixelScale);
            if(ca==null||cb==null)return "Raumgruppen: keine belastbare Doppelpose";
            double d=0;for(int i=0;i<3;i++){double v=ca[i]-cb[i];d+=v*v;}
            return String.format(java.util.Locale.GERMANY,"Raumgruppen: %d/%d Inlier · Kameradifferenz %.2f cm · %s",
                a.size(),b.size(),100*Math.sqrt(d),d<=.0025?"innerhalb 5 cm":"über 5 cm");
        }catch(RuntimeException e){return "Raumgruppen: Prüfung nicht verfügbar";}
    }

    /** Each reference descriptor row must correspond to one measured 3D landmark.
     * Intrinsics must correspond to the current camera image, not the reference camera. */
    static Result solve(Mat referenceDescriptors, List<Point3> landmarks,
                        Mat currentDescriptors, List<Point> currentPixels, Mat intrinsics) {
        return solve(referenceDescriptors,landmarks,currentDescriptors,currentPixels,intrinsics,null);
    }

    static Result solve(Mat referenceDescriptors, List<Point3> landmarks,
                        Mat currentDescriptors, List<Point> currentPixels, Mat intrinsics,int[] globalReverse) {
        return solve(referenceDescriptors,landmarks,currentDescriptors,currentPixels,intrinsics,globalReverse,i->true);
    }
    static Result solve(Mat referenceDescriptors,List<Point3> landmarks,
                        Mat currentDescriptors,List<Point> currentPixels,Mat intrinsics,int[] globalReverse,
                        java.util.function.IntPredicate eligible){
        diagnostic.set("Prüfung läuft");guideMatches.set(0);
        if(referenceDescriptors.empty() || currentDescriptors.rows()<2 ||
           referenceDescriptors.rows()!=landmarks.size() ||
           currentDescriptors.rows()!=currentPixels.size()) return reject("Ungültige Merkmale");
        DescriptorMatcher matcher=DescriptorMatcher.create(DescriptorMatcher.BRUTEFORCE_HAMMING);
        List<MatOfDMatch> pairs=new ArrayList<>(), reversePairs=new ArrayList<>();
        MatOfPoint3f world=new MatOfPoint3f();
        MatOfPoint2f pixels=new MatOfPoint2f(), projected=new MatOfPoint2f();
        MatOfDouble distortion=new MatOfDouble();
        Mat r=new Mat(), t=new Mat(), inliers=new Mat();
        try {
            matcher.knnMatch(referenceDescriptors,currentDescriptors,pairs,2);
            int[] reverse=globalReverse;
            if(reverse==null){
                matcher.knnMatch(currentDescriptors,referenceDescriptors,reversePairs,2);
                reverse=new int[currentDescriptors.rows()];
                java.util.Arrays.fill(reverse,-1);
                for(MatOfDMatch pair:reversePairs){
                    DMatch[] m=pair.toArray();
                    if(m.length==2 && m[0].distance<0.75*m[1].distance)
                        reverse[m[0].queryIdx]=m[0].trainIdx;
                }
            }else if(reverse.length!=currentDescriptors.rows()){
                return reject("Ungültige globale Treffer");
            }
            List<Point3> xyz=new ArrayList<>();
            List<Point> uv=new ArrayList<>();
            List<Integer> referenceRows=new ArrayList<>(),imageRows=new ArrayList<>();
            java.util.Set<Integer> used=new java.util.HashSet<>();
            for(MatOfDMatch pair:pairs) {
                DMatch[] m=pair.toArray();
                if(m.length==2 && m[0].distance<0.75*m[1].distance && reverse[m[0].trainIdx]==m[0].queryIdx
                        && eligible.test(m[0].queryIdx)&&used.add(m[0].trainIdx)) {
                    xyz.add(landmarks.get(m[0].queryIdx));
                    uv.add(currentPixels.get(m[0].trainIdx));
                    referenceRows.add(m[0].queryIdx);imageRows.add(m[0].trainIdx);
                }
            }
            guideMatches.set(xyz.size());
            if(xyz.size()<12) return reject("ORB Treffer "+xyz.size()+"/12 · Referenz "+landmarks.size()+" · Bild "+currentPixels.size());
            double fx=intrinsics.get(0,0)[0],fy=intrinsics.get(1,1)[0];
            if(!Double.isFinite(fx)||!Double.isFinite(fy)||fx<=0||fy<=0)return reject("Ungültige Kamerakalibrierung");
            double pixelScale=reprojectionScale(fx,fy);
            world.fromList(xyz); pixels.fromList(uv);
            if(!Calib3d.solvePnPRansac(world,pixels,intrinsics,distortion,r,t,false,1000,(float)(3*pixelScale),0.99,inliers,Calib3d.SOLVEPNP_EPNP)) return reject("PnP fehlgeschlagen · Treffer "+xyz.size());
            int requiredFrames=LocalReferenceRouteMath.requiredFrames(inliers.rows(),xyz.size());
            if(requiredFrames==0) return reject("RANSAC "+inliers.rows()+"/"+xyz.size()+" · zu wenige sichere Treffer");
            // Refine only on RANSAC inliers, never on rejected matches.
            MatOfPoint3f goodWorld=new MatOfPoint3f();
            MatOfPoint2f goodPixels=new MatOfPoint2f();
            try {
                List<Point3> goodXyz=new ArrayList<>();
                List<Point> goodUv=new ArrayList<>();
                for(int i=0;i<inliers.rows();i++) {
                    int k=(int)inliers.get(i,0)[0];
                    goodXyz.add(xyz.get(k)); goodUv.add(uv.get(k));
                }
                goodWorld.fromList(goodXyz); goodPixels.fromList(goodUv);
                if(!Calib3d.solvePnP(goodWorld,goodPixels,intrinsics,distortion,r,t,true,Calib3d.SOLVEPNP_ITERATIVE)) return reject("PnP Verfeinerung fehlgeschlagen");
            } finally { goodWorld.release(); goodPixels.release(); }
            Mat rotation=new Mat();
            try {
                Calib3d.Rodrigues(r,rotation);
                double[] axis=new double[3]; rotation.get(2,0,axis);
                double tz=t.get(2,0)[0];
                for(int i=0;i<inliers.rows();i++) {
                    Point3 p=xyz.get((int)inliers.get(i,0)[0]);
                    double depth=axis[0]*p.x+axis[1]*p.y+axis[2]*p.z+tz;
                    if(!Double.isFinite(depth)||depth<=0.05) return reject("Ungültige Tiefe");
                }
            } finally { rotation.release(); }
            Calib3d.projectPoints(world,r,t,intrinsics,distortion,projected);
            Point[] predicted=projected.toArray();
            double sum=0;
            double minX=Double.POSITIVE_INFINITY,minY=Double.POSITIVE_INFINITY;
            double maxX=Double.NEGATIVE_INFINITY,maxY=Double.NEGATIVE_INFINITY;
            for(int i=0;i<inliers.rows();i++) {
                int k=(int)inliers.get(i,0)[0];
                Point observed=uv.get(k);
                minX=Math.min(minX,observed.x); maxX=Math.max(maxX,observed.x);
                minY=Math.min(minY,observed.y); maxY=Math.max(maxY,observed.y);
                double dx=predicted[k].x-observed.x,dy=predicted[k].y-observed.y;
                sum+=dx*dx+dy*dy;
            }
            // Reject tightly clustered matches: a low pixel error alone is not reliable.
            double spread=requiredFrames==4?0.12:0.08;
            if(!(fx>0 && fy>0) || maxX-minX<spread*fx || maxY-minY<spread*fy) return reject("Merkmale zu eng verteilt · Inlier "+inliers.rows());
            double rms=Math.sqrt(sum/inliers.rows());
            if(!Double.isFinite(rms)||rms>(requiredFrames==4?2.5:3.0)*pixelScale) return reject("Projektionsfehler "+rms+" px · normiert "+(rms/pixelScale)+" px");
            double[] rv=new double[3],tv=new double[3];
            r.get(0,0,rv);t.get(0,0,tv);
            for(int i=0;i<3;i++) if(!Double.isFinite(rv[i])||!Double.isFinite(tv[i])) return reject("Ungültige Pose");
            int[] reference=new int[inliers.rows()],image=new int[inliers.rows()];
            for(int i=0;i<reference.length;i++){
                int k=(int)inliers.get(i,0)[0];reference[i]=referenceRows.get(k);image[i]=imageRows.get(k);
            }
            diagnostic.set(spatialShadow(xyz,uv,inliers,intrinsics,distortion,fx,fy,pixelScale));
            int n=xyz.size();
            double[] px=new double[n],py=new double[n],ux=new double[n],uy=new double[n];
            boolean[] accepted=new boolean[n];
            for(int i=0;i<inliers.rows();i++)accepted[(int)inliers.get(i,0)[0]]=true;
            for(int i=0;i<n;i++){
                px[i]=predicted[i].x;py[i]=predicted[i].y;ux[i]=uv.get(i).x;uy[i]=uv.get(i).y;
            }
            ArSceneMotionEvidence.Result scene=ArSceneMotionEvidence.assess(px,py,ux,uy,accepted,
                    intrinsics.get(0,2)[0],intrinsics.get(1,2)[0],fx,fy,pixelScale);
            return new Result(rv,tv,inliers.rows(),xyz.size(),rms,reference,image,scene);
        } finally {
            for(MatOfDMatch pair:pairs) pair.release();
            for(MatOfDMatch pair:reversePairs) pair.release();
            world.release();pixels.release();projected.release();distortion.release();
            r.release();t.release();inliers.release();matcher.clear();
        }
    }
}
