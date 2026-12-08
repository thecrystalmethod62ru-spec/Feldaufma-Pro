package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Plan-view clipping only; no burial depth is inferred from observations. */
final class ArUtilityCoverage {
    private ArUtilityCoverage(){}

    static double[] coveredInterval(double px,double pz,double qx,double qz,double[] section){
        if(section==null||section.length!=5)return null;
        for(double value:section)if(!Double.isFinite(value))return null;
        if(!Double.isFinite(px)||!Double.isFinite(pz)||!Double.isFinite(qx)||!Double.isFinite(qz))return null;
        double dx=section[2]-section[0],dz=section[3]-section[1],length=Math.hypot(dx,dz);
        if(!Double.isFinite(length)||length<1e-8||section[4]<=0)return null;
        double ux=dx/length,uz=dz/length;
        double x=px-section[0],z=pz-section[1],vx=qx-px,vz=qz-pz;
        double[] pos={x*ux+z*uz,-x*uz+z*ux},delta={vx*ux+vz*uz,-vx*uz+vz*ux};
        double[] min={0,-section[4]},max={length,section[4]};
        double lo=0,hi=1;
        for(int i=0;i<2;i++){
            if(!Double.isFinite(pos[i])||!Double.isFinite(delta[i]))return null;
            if(Math.abs(delta[i])<1e-10){if(pos[i]<min[i]||pos[i]>max[i])return null;continue;}
            double a=(min[i]-pos[i])/delta[i],b=(max[i]-pos[i])/delta[i];
            lo=Math.max(lo,Math.min(a,b));hi=Math.min(hi,Math.max(a,b));
            if(hi-lo<1e-8)return null;
        }
        return new double[]{lo,hi};
    }

    /** Complement of the union, with overlapping and adjacent sections merged. */
    static List<double[]> uncovered(double px,double pz,double qx,double qz,List<double[]> sections){
        List<double[]> covered=new ArrayList<>(),remaining=new ArrayList<>();
        if(sections!=null)for(double[] section:sections){
            double[] interval=coveredInterval(px,pz,qx,qz,section);
            if(interval!=null)covered.add(interval);
        }
        covered.sort(Comparator.comparingDouble(interval->interval[0]));
        double cursor=0;
        for(double[] interval:covered){
            if(interval[0]>cursor+1e-8)remaining.add(new double[]{cursor,interval[0]});
            cursor=Math.max(cursor,interval[1]);
        }
        if(cursor<1-1e-8)remaining.add(new double[]{cursor,1});
        return remaining;
    }
}
