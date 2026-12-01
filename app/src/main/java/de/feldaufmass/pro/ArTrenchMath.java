package de.feldaufmass.pro;

final class ArTrenchMath {
    private ArTrenchMath(){}
    static double area(double[] x,double[] y){
        if(x==null||y==null||x.length!=4||y.length!=4)return Double.NaN;
        double sum=0;
        for(int i=0;i<4;i++){
            if(!Double.isFinite(x[i])||!Double.isFinite(y[i]))return Double.NaN;
            int j=(i+1)%4;
            sum+=(x[i]-x[0])*(y[j]-y[0])-(x[j]-x[0])*(y[i]-y[0]);
        }
        double result=Math.abs(sum)/2;
        return Double.isFinite(result)&&result>0?result:Double.NaN;
    }
    static double volume(double distance,double first,double second){
        if(!Double.isFinite(distance)||distance<0||!Double.isFinite(first)||first<=0||!Double.isFinite(second)||second<=0)return Double.NaN;
        double result=distance*(first/2+second/2);
        return Double.isFinite(result)?result:Double.NaN;
    }
}
