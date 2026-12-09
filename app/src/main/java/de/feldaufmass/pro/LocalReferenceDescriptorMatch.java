package de.feldaufmass.pro;

/** Local descriptor ranking. Appearance may propose a correspondence;
 * the independent metric and overlap gates still decide whether to save. */
final class LocalReferenceDescriptorMatch {
    static final int STRICT=48, CONDITIONAL=64, NONE=257;
    static final double COMPETITOR_RADIUS=.12;
    static int hamming(byte[] a,int offsetA,byte[] b,int offsetB){
        int bits=0;
        for(int i=0;i<32;i++)bits+=Integer.bitCount((a[offsetA+i]^b[offsetB+i])&255);
        return bits;
    }
    static final class Rank {
        int first=-1,best=NONE,second=NONE;
        boolean spatial;
        double metresSquared=Double.POSITIVE_INFINITY;
        void offer(int index,int distance,boolean metric,double errorSquared){
            if(distance<best){
                second=best;best=distance;first=index;spatial=metric;metresSquared=errorSquared;
            }else if(distance<second)second=distance;
        }
        boolean ambiguous(){return second!=NONE&&best*4>=second*3;}
        boolean accepted(){
            if(first<0||!spatial||best>CONDITIONAL||ambiguous())return false;
            // A lone descriptor candidate has no ratio evidence. Keep the
            // original absolute limit; a weaker match requires a competitor.
            return best<=STRICT||second!=NONE;
        }
    }
}
