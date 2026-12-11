package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/** Read-only metric proposal. Caller must supply verified metric surface points
 * on one straight circular pipe and its axis, in the same coordinate system.
 * Never use image pixels, trench tolerance or confidence as metric accuracy.
 * No inferred medium, material, wall thickness or automatic project edits. */
final class ArUtilityMetricEvidence {
    static final class Estimate {
        final double outerMm, residualMm, uncertaintyMm, coverageDegrees;
        Estimate(double outer,double residual,double uncertainty,double coverage){
            outerMm=outer;residualMm=residual;uncertaintyMm=uncertainty;coverageDegrees=coverage;
        }
    }
    private static boolean vector(double[] a){
        if(a==null||a.length!=3)return false;
        for(double v:a)if(!Double.isFinite(v))return false;
        return true;
    }
    private static double dot(double[] a,double[] b){return a[0]*b[0]+a[1]*b[1]+a[2]*b[2];}
    private static double[] cross(double[] a,double[] b){
        return new double[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};
    }
    private static double[] unit(double[] a){
        double n=Math.sqrt(dot(a,a));
        if(!Double.isFinite(n)||n<1e-8)return null;
        return new double[]{a[0]/n,a[1]/n,a[2]/n};
    }
    static Estimate fit(double[][] points,double[] axis,double pointUncertaintyMm){
        if(points==null||points.length<6||points.length>512||!vector(axis)
                ||!Double.isFinite(pointUncertaintyMm)||pointUncertaintyMm<=0||pointUncertaintyMm>100)return null;
        double[] a=unit(axis);
        if(a==null)return null;
        double[] u=unit(cross(a,Math.abs(a[2])<.8?new double[]{0,0,1}:new double[]{1,0,0}));
        if(u==null)return null;
        double[] v=cross(a,u);
        if(!vector(points[0]))return null;
        double[] x=new double[points.length],y=new double[points.length];
        double mx=0,my=0,lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        for(int i=0;i<points.length;i++){
            if(!vector(points[i]))return null;
            double[] p={points[i][0]-points[0][0],points[i][1]-points[0][1],points[i][2]-points[0][2]};
            x[i]=dot(p,u);y[i]=dot(p,v);
            mx+=x[i];my+=y[i];double z=dot(p,a);lo=Math.min(lo,z);hi=Math.max(hi,z);
        }
        // A broad longitudinal spread increases the risk of mixed sections,
        // reducers and axis errors. Require local cross-section evidence.
        if(hi-lo>.08)return null;
        mx/=x.length;my/=y.length;
        double xx=0,xy=0,yy=0,xq=0,yq=0,qmean=0;
        for(int i=0;i<x.length;i++){
            x[i]-=mx;y[i]-=my;
            double q=x[i]*x[i]+y[i]*y[i];
            xx+=x[i]*x[i];xy+=x[i]*y[i];yy+=y[i]*y[i];xq+=x[i]*q;yq+=y[i]*q;qmean+=q;
        }
        double det=xx*yy-xy*xy,trace=xx+yy;
        if(!Double.isFinite(det)||trace<=1e-12||det/(trace*trace)<.025)return null;
        double cx=(yy*xq-xy*yq)/(2*det),cy=(xx*yq-xy*xq)/(2*det);
        double radius=Math.sqrt(qmean/x.length+cx*cx+cy*cy);
        if(!Double.isFinite(radius)||radius<.005||radius>1.5)return null;
        double maxResidual=0;
        double[] angles=new double[x.length];
        for(int i=0;i<x.length;i++){
            double dx=x[i]-cx,dy=y[i]-cy;
            maxResidual=Math.max(maxResidual,Math.abs(Math.hypot(dx,dy)-radius)*1000);
            angles[i]=Math.atan2(dy,dx);
        }
        java.util.Arrays.sort(angles);
        double gap=angles[0]+2*Math.PI-angles[angles.length-1];
        int start=0;
        for(int i=1;i<angles.length;i++){
            double g=angles[i]-angles[i-1];
            if(g>gap){gap=g;start=i;}
        }
        double coverage=Math.toDegrees(2*Math.PI-gap);
        // Repeated samples from a few patches must not masquerade as dense
        // cross-section evidence. Traverse the observed arc without its largest gap.
        int support=1;
        double previous=angles[start],lastSupport=previous;
        for(int i=1;i<angles.length;i++){
            int index=(start+i)%angles.length;
            double angle=angles[index]+(index<start?2*Math.PI:0);
            if(angle-previous>Math.toRadians(60))return null;
            if(angle-lastSupport>=Math.toRadians(8)){support++;lastSupport=angle;}
            previous=angle;
        }
        if(support<6)return null;
        if(coverage<150||maxResidual>Math.max(3,pointUncertaintyMm))return null;
        // Conservative heuristic interval, not a calibrated confidence interval.
        // Partial arcs amplify centre/radius sensitivity. No sqrt(n) reduction
        // because depth and pose errors may be correlated across observations.
        double uncertainty=2*(pointUncertaintyMm+maxResidual)*Math.max(1,180/coverage);
        if(uncertainty>=radius*2000*.5)return null;
        return new Estimate(radius*2000,maxResidual,uncertainty,coverage);
    }
    /**
     * Compare local cross-sections of the same visually tracked straight pipe.
     * Caller must establish object identity and metric provenance first.
     * Require overlapping uncertainty intervals; retain the union of catalog
     * candidates rather than falsely improving accuracy from correlated depth.
     * A reducer, flange or ambiguous observation must not yield a diameter.
     */
    static List<Integer> candidateDiametersAcrossSections(List<Estimate> sections,String confirmedCatalogKey){
        if(sections==null||sections.size()<2||sections.size()>32)return Collections.emptyList();
        double lower=Double.NEGATIVE_INFINITY,upper=Double.POSITIVE_INFINITY;
        TreeSet<Integer> candidates=new TreeSet<>();
        TreeSet<Integer> common=null;
        for(Estimate section:sections){
            List<Integer> local=candidateDiameters(section,confirmedCatalogKey);
            if(local.isEmpty())return Collections.emptyList();
            lower=Math.max(lower,section.outerMm-section.uncertaintyMm);
            upper=Math.min(upper,section.outerMm+section.uncertaintyMm);
            if(lower>upper)return Collections.emptyList();
            candidates.addAll(local);
            if(common==null)common=new TreeSet<>(local);
            else common.retainAll(local);
            if(common.isEmpty())return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<>(candidates));
    }
    static List<Integer> candidateDiameters(Estimate e,String confirmedCatalogKey){
        if(e==null||!Double.isFinite(e.outerMm)||!Double.isFinite(e.uncertaintyMm)
                ||!Double.isFinite(e.residualMm)||!Double.isFinite(e.coverageDegrees)
                ||e.outerMm<10||e.outerMm>3000||e.uncertaintyMm<=0
                ||e.uncertaintyMm>=e.outerMm*.5||e.residualMm<0
                ||e.coverageDegrees<150||e.coverageDegrees>360)return Collections.emptyList();
        PipeCatalog.Entry selected=ArAiDiameterCommand.currentEntry(confirmedCatalogKey);
        // A missing confirmation permits broad read-only suggestions; a stale or
        // invalid supplied confirmation must never silently widen the family.
        if(confirmedCatalogKey!=null&&selected==null)return Collections.emptyList();
        TreeSet<Integer> sizes=new TreeSet<>();
        for(PipeCatalog.Entry entry:PipeCatalog.entries()){
            // A confirmed family narrows sizes only; vision cannot establish it.
            if(selected!=null&&(!entry.medium.equals(selected.medium)||!entry.material.equals(selected.material)
                    ||!entry.series.equals(selected.series)))continue;
            if(Math.abs(entry.diameter-e.outerMm)<=e.uncertaintyMm)sizes.add(entry.diameter);
        }
        return Collections.unmodifiableList(new ArrayList<>(sizes));
    }
}
