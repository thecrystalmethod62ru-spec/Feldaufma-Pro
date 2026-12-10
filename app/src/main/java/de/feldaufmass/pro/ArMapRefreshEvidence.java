package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;

/** Acknowledges new verified map coverage, not absolute survey accuracy.
 * Used only after a successful map transaction; never edits a landmark. */
final class ArMapRefreshEvidence {
    private static final int MAX_VIEWS=64,MAX_LANDMARKS=4096;
    private final List<float[]> views=new ArrayList<>();
    private final List<double[]> points=new ArrayList<>();
    void landmark(double x,double y,double z){
        double[] p={x,y,z};
        if(points.size()<MAX_LANDMARKS&&ArCoverageMemory.key(p)!=null)points.add(p);
    }
    void view(float[] pose){
        if(pose==null||pose.length!=7||views.size()>=MAX_VIEWS)return;
        for(float v:pose)if(!Float.isFinite(v))return;
        if(ArCoverageMemory.key(new double[]{pose[0],pose[1],pose[2]})!=null)views.add(pose.clone());
    }
    private static double distance(double[] a,double[] b){
        double x=a[0]-b[0],y=a[1]-b[1],z=a[2]-b[2];return x*x+y*y+z*z;
    }
    List<double[]> qualifiedCells(){
        LinkedHashMap<String,List<double[]>> cells=new LinkedHashMap<>();
        for(float[] p:views){
            double[] v={p[0],p[1],p[2]};
            cells.computeIfAbsent(ArCoverageMemory.key(v),k->new ArrayList<>()).add(v);
        }
        List<double[]> out=new ArrayList<>();
        for(List<double[]> cell:cells.values()){
            double[] first=cell.get(0);
            boolean diverse=false;
            for(double[] p:cell)if(distance(first,p)>=.09){diverse=true;break;}
            if(!diverse)continue;
            HashSet<String> distinct=new HashSet<>();
            for(double[] p:points){
                if(distance(first,p)>16)continue;
                distinct.add((long)Math.floor(p[0]/.25)+":"+(long)Math.floor(p[1]/.25)+":"+(long)Math.floor(p[2]/.25));
                if(distinct.size()>=8)break;
            }
            if(distinct.size()>=8)out.add(first.clone());
        }
        return out;
    }
}
