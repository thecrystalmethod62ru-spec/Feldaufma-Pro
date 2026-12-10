package de.feldaufmass.pro;

/** Explicit assistant object identity independent of capture mode. */
final class ArAiObjectContext {
    private String utilityId;
    synchronized String selected(){return utilityId;}
    synchronized void select(String id){
        if(id==null||id.isEmpty())throw new IllegalArgumentException("Leitungs-ID fehlt");
        utilityId=id;
    }
    synchronized void clear(){utilityId=null;}
    synchronized ArMeasure.UtilityLine resolve(ArMeasure measure){
        if(utilityId==null||measure==null)return null;
        for(ArMeasure.UtilityLine line:measure.utilities())
            if(utilityId.equals(line.id))return line;
        utilityId=null;return null;
    }
    static double distance(float[] xy,double x,double y,double width,double height){
        if(xy==null||width<=0||height<=0)return Double.POSITIVE_INFINITY;
        double best=Double.POSITIVE_INFINITY;
        for(int i=0;i+1<xy.length;i+=2){
            double ax=xy[i]*width,ay=xy[i+1]*height;
            if(!Double.isFinite(ax)||!Double.isFinite(ay))continue;
            best=Math.min(best,Math.hypot(x-ax,y-ay));
            if(i<2)continue;
            double bx=xy[i-2]*width,by=xy[i-1]*height;
            if(!Double.isFinite(bx)||!Double.isFinite(by))continue;
            double dx=bx-ax,dy=by-ay,n=dx*dx+dy*dy;
            if(n<=1e-8)continue;
            double t=Math.max(0,Math.min(1,((x-ax)*dx+(y-ay)*dy)/n));
            best=Math.min(best,Math.hypot(x-ax-t*dx,y-ay-t*dy));
        }
        return best;
    }
}
