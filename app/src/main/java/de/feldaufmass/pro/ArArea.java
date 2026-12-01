package de.feldaufmass.pro;

import java.util.List;

/** Area of a simple polygon projected onto the horizontal X/Z plane. */
final class ArArea {
    private static double cross(ArMeasure.Point a,ArMeasure.Point b,ArMeasure.Point c){
        return (b.x-a.x)*(c.z-a.z)-(b.z-a.z)*(c.x-a.x);
    }
    private static boolean on(ArMeasure.Point a,ArMeasure.Point b,ArMeasure.Point c){
        return Math.abs(cross(a,b,c))<1e-9&&c.x>=Math.min(a.x,b.x)-1e-9&&c.x<=Math.max(a.x,b.x)+1e-9&&c.z>=Math.min(a.z,b.z)-1e-9&&c.z<=Math.max(a.z,b.z)+1e-9;
    }
    private static boolean intersects(ArMeasure.Point a,ArMeasure.Point b,ArMeasure.Point c,ArMeasure.Point d){
        return (cross(a,b,c)*cross(a,b,d)<0&&cross(c,d,a)*cross(c,d,b)<0)||on(a,b,c)||on(a,b,d)||on(c,d,a)||on(c,d,b);
    }
    static double[] compute(List<ArMeasure.Point> p,double scale){
        int n=p.size();
        if(n<3||!Double.isFinite(scale)||scale<=0)throw new IllegalArgumentException("Ungültige Fläche");
        double sum=0,perimeter=0;
        ArMeasure.Point origin=p.get(0);
        for(int i=0;i<n;i++){
            ArMeasure.Point a=p.get(i),b=p.get((i+1)%n);
            if(a.horizontalTo(b)<0.001)throw new IllegalArgumentException("Doppelte Eckpunkte");
            for(int j=i+1;j<n;j++){
                if(j==i+1||(i==0&&j==n-1))continue;
                if(intersects(a,b,p.get(j),p.get((j+1)%n)))throw new IllegalArgumentException("Fläche überschneidet sich – Eckpunkte umlaufend auswählen");
            }
            sum+=(a.x-origin.x)*(b.z-origin.z)-(b.x-origin.x)*(a.z-origin.z);
            perimeter+=a.horizontalTo(b);
        }
        double area=Math.abs(sum)*0.5*scale*scale;
        if(!Double.isFinite(area)||area<0.000001||!Double.isFinite(perimeter*scale))throw new IllegalArgumentException("Keine gültige Grundfläche");
        return new double[]{area,perimeter*scale};
    }
}
