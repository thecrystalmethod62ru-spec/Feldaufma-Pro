package de.feldaufmass.pro;

import org.opencv.core.*;
import org.opencv.calib3d.Calib3d;
import org.opencv.features2d.DescriptorMatcher;
import java.util.ArrayList;
import java.util.List;

/** Experimental offline 3D-to-2D pose solver. Coordinates are metric project coordinates.
 * Not connected to production AR until independently validated. */
final class LocalReferenceExperiment {
    static final class Result {
        final double[] rotationVector, translation;
        final int inliers;
        final double rmsPixels;
        Result(double[] r, double[] t, int n, double rms) {
            rotationVector=r; translation=t; inliers=n; rmsPixels=rms;
        }
    }

    /** Each reference descriptor row must correspond to one measured 3D landmark.
     * Intrinsics must correspond to the current camera image, not the reference camera. */
    static Result solve(Mat referenceDescriptors, List<Point3> landmarks,
                        Mat currentDescriptors, List<Point> currentPixels, Mat intrinsics) {
        if(referenceDescriptors.empty() || currentDescriptors.rows()<2 ||
           referenceDescriptors.rows()!=landmarks.size() ||
           currentDescriptors.rows()!=currentPixels.size()) return null;
        DescriptorMatcher matcher=DescriptorMatcher.create(DescriptorMatcher.BRUTEFORCE_HAMMING);
        List<MatOfDMatch> pairs=new ArrayList<>();
        MatOfPoint3f world=new MatOfPoint3f();
        MatOfPoint2f pixels=new MatOfPoint2f(), projected=new MatOfPoint2f();
        MatOfDouble distortion=new MatOfDouble();
        Mat r=new Mat(), t=new Mat(), inliers=new Mat();
        try {
            matcher.knnMatch(referenceDescriptors,currentDescriptors,pairs,2);
            List<Point3> xyz=new ArrayList<>();
            List<Point> uv=new ArrayList<>();
            java.util.Set<Integer> used=new java.util.HashSet<>();
            for(MatOfDMatch pair:pairs) {
                DMatch[] m=pair.toArray();
                if(m.length==2 && m[0].distance<0.75*m[1].distance && used.add(m[0].trainIdx)) {
                    xyz.add(landmarks.get(m[0].queryIdx));
                    uv.add(currentPixels.get(m[0].trainIdx));
                }
            }
            if(xyz.size()<12) return null;
            world.fromList(xyz); pixels.fromList(uv);
            if(!Calib3d.solvePnPRansac(world,pixels,intrinsics,distortion,r,t,false,200,3f,0.99,inliers,Calib3d.SOLVEPNP_EPNP)) return null;
            if(inliers.rows()<10 || inliers.rows()<xyz.size()*0.5) return null;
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
                if(!Calib3d.solvePnP(goodWorld,goodPixels,intrinsics,distortion,r,t,true,Calib3d.SOLVEPNP_ITERATIVE)) return null;
            } finally { goodWorld.release(); goodPixels.release(); }
            Calib3d.projectPoints(world,r,t,intrinsics,distortion,projected);
            Point[] predicted=projected.toArray();
            double sum=0;
            for(int i=0;i<inliers.rows();i++) {
                int k=(int)inliers.get(i,0)[0];
                double dx=predicted[k].x-uv.get(k).x,dy=predicted[k].y-uv.get(k).y;
                sum+=dx*dx+dy*dy;
            }
            double rms=Math.sqrt(sum/inliers.rows());
            if(!Double.isFinite(rms)||rms>3) return null;
            double[] rv=new double[3],tv=new double[3];
            r.get(0,0,rv);t.get(0,0,tv);
            return new Result(rv,tv,inliers.rows(),rms);
        } finally {
            for(MatOfDMatch pair:pairs) pair.release();
            world.release();pixels.release();projected.release();distortion.release();
            r.release();t.release();inliers.release();matcher.clear();
        }
    }
}
