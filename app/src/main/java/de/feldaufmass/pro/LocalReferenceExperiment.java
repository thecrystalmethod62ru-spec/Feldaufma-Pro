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
        Result(double[] r,double[] t,int n,int matches,double rms){
            this(r,t,n,matches,rms,new int[0],new int[0]);
        }
        Result(double[] r,double[] t,int n,int matches,double rms,int[] reference,int[] image){
            rotationVector=r;translation=t;inliers=n;this.matches=matches;rmsPixels=rms;
            inlierReferenceRows=reference;inlierImageRows=image;
        }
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
            return new Result(rv,tv,inliers.rows(),xyz.size(),rms,reference,image);
        } finally {
            for(MatOfDMatch pair:pairs) pair.release();
            for(MatOfDMatch pair:reversePairs) pair.release();
            world.release();pixels.release();projected.release();distortion.release();
            r.release();t.release();inliers.release();matcher.clear();
        }
    }
}
