package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Pure Java geometry shared by the OpenCV experiment and JVM regression tests. */
final class LocalReferenceRouteMath {
    private LocalReferenceRouteMath(){}
    private static void validate(float[] point){
        if(point==null||point.length!=3)throw new IllegalArgumentException("Invalid route point");
        for(float v:point)if(!Float.isFinite(v))throw new IllegalArgumentException("Invalid route point");
    }
    private static void validate(double[] values,int size){
        if(values==null||values.length!=size)throw new IllegalArgumentException("Invalid transform");
        for(double v:values)if(!Double.isFinite(v))throw new IllegalArgumentException("Invalid transform");
    }
    static ArrayList<float[]> append(List<float[]> saved,List<float[]> journal,List<float[]> local,double[] origin,double[] rotation){
        validate(origin,3);validate(rotation,9);
        if(saved==null||local==null||local.size()<saved.size()||local.size()>100)throw new IllegalArgumentException("Invalid route size");
        List<float[]> prefix=saved;
        if(journal!=null){
            if(journal.size()<saved.size()||journal.size()>local.size())throw new IllegalArgumentException("Invalid journal size");
            for(int i=0;i<saved.size();i++)if(!Arrays.equals(saved.get(i),journal.get(i)))throw new IllegalArgumentException("Journal differs from saved route");
            prefix=journal;
        }
        ArrayList<float[]> result=new ArrayList<>();
        for(float[] p:prefix){validate(p);result.add(p.clone());}
        for(int i=prefix.size();i<local.size();i++){
            float[] p=local.get(i),q=new float[3];validate(p);
            for(int j=0;j<3;j++){
                double v=origin[j];for(int k=0;k<3;k++)v+=rotation[j*3+k]*p[k];
                q[j]=(float)v;
            }
            validate(q);result.add(q);
        }
        return result;
    }
    // Lower match ratio is only a candidate, not an accepted position.
    // Stronger spatial/pixel checks and an additional stable frame are mandatory.
    static int requiredFrames(int inliers,int matches){
        if(matches<12||inliers<0||inliers>matches)return 0;
        if(inliers>=10&&2L*inliers>=matches)return 3;
        if(inliers>=15&&5L*inliers>=2L*matches)return 4;
        return 0;
    }
    static double maxShift(List<float[]> route,float[] pivot,double[] before,double[] beforeRotation,double[] after,double[] afterRotation){
        validate(pivot);validate(before,3);validate(after,3);validate(beforeRotation,9);validate(afterRotation,9);
        double max=0;
        for(int k=-1;k<route.size();k++){
            float[] point=k<0?pivot:route.get(k);validate(point);
            double squared=0;
            for(int j=0;j<3;j++){
                double delta=after[j]-before[j];
                for(int i=0;i<3;i++)delta+=(afterRotation[j*3+i]-beforeRotation[j*3+i])*((double)point[i]-pivot[i]);
                squared+=delta*delta;
            }
            max=Math.max(max,squared);
        }
        return Math.sqrt(max);
    }
}
