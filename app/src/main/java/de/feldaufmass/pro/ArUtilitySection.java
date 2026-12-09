package de.feldaufmass.pro;

/** Representative measured crown within the overlap of a utility and a trench section. */
final class ArUtilitySection {
    final double station,offset,crown;
    private ArUtilitySection(double station,double offset,double crown){
        this.station=station;this.offset=offset;this.crown=crown;
    }
    static ArUtilitySection project(ArMeasure.Point a,ArMeasure.Point b,ArMeasure.UtilityLine line,
                                    double width,double dia,double scale){
        double length=a.horizontalTo(b);
        if(length<1e-6||line.vertices.isEmpty())return null;
        double ux=(b.x-a.x)/length,uz=(b.z-a.z)/length;
        boolean knownDiameter=Double.isFinite(dia)&&dia>0;
        double best=Double.POSITIVE_INFINITY,station=0,offset=0,crown=0;
        // Choose the intersection nearest the section midpoint, within its actual measured overlap.
        for(int k=0;k<Math.max(1,line.vertices.size()-1);k++){
            ArMeasure.Point p=line.vertices.get(k),q=line.vertices.get(Math.min(k+1,line.vertices.size()-1));
            double sp=(p.x-a.x)*ux+(p.z-a.z)*uz,sq=(q.x-a.x)*ux+(q.z-a.z)*uz;
            double op=(-(p.x-a.x)*uz+(p.z-a.z)*ux)*scale,oq=(-(q.x-a.x)*uz+(q.z-a.z)*ux)*scale;
            double lo=0,hi=1,ds=sq-sp,doff=oq-op,limit=(width+(knownDiameter?dia:0))/2;
            if(Math.abs(ds)<1e-9){if(sp<0||sp>length)continue;}
            else{double t0=-sp/ds,t1=(length-sp)/ds;lo=Math.max(lo,Math.min(t0,t1));hi=Math.min(hi,Math.max(t0,t1));}
            if(Math.abs(doff)<1e-9){if(Math.abs(op)>limit)continue;}
            else{double t0=(-limit-op)/doff,t1=(limit-op)/doff;lo=Math.max(lo,Math.min(t0,t1));hi=Math.min(hi,Math.max(t0,t1));}
            if(lo>hi)continue;
            double t=Math.abs(ds)<1e-9?(lo+hi)/2:Math.max(lo,Math.min(hi,(length/2-sp)/ds));
            double at=sp+ds*t,score=Math.abs(at-length/2);
            if(score>=best)continue;
            best=score;station=at;offset=op+doff*t;crown=p.y+(q.y-p.y)*t-(a.y+(b.y-a.y)*at/length);
        }
        return Double.isFinite(best)?new ArUtilitySection(station*scale,offset,crown*scale):null;
    }
}
