package de.feldaufmass.pro;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Material rendering independent of pipe geometry and touch handling. */
final class ProfileMaterialRenderer {
    enum Pattern { ASPHALT, GRAVEL, BACKFILL, NATIVE_SOIL, SAND }
    private ProfileMaterialRenderer(){}
    /** Quiet contextual texture outside the excavation; not an inferred soil classification. */
    static void drawGroundContext(Canvas c,Paint p,int viewWidth,int viewHeight,float d,float l,float t,float r,float b){
        l=Math.max(0,l);t=Math.max(0,t);r=Math.min(viewWidth,r);b=Math.min(viewHeight,b);
        if(r<=l||b<=t)return;
        c.save();c.clipRect(l,t,r,b);
        p.setStyle(Paint.Style.FILL);p.setColor(0xff000000);c.drawRect(l,t,r,b,p);
        float step=15*d;
        p.setStyle(Paint.Style.STROKE);p.setColor(0xff454b4d);p.setStrokeWidth(Math.max(.5f,.6f*d));
        for(float k=(float)Math.floor((l+t)/step)*step;k<r+b;k+=step)c.drawLine(k-b,b,k-t,t,p);
        p.setStyle(Paint.Style.FILL);c.restore();
    }

    static void draw(Canvas c,Paint p,int viewWidth,int viewHeight,float d,float l,float t,float r,float b,Pattern pattern){
        l=Math.max(0,l);t=Math.max(0,t);r=Math.min(viewWidth,r);b=Math.min(viewHeight,b);
        if(r<=l||b<=t)return;
        p.setStyle(Paint.Style.FILL);p.setColor(pattern==Pattern.ASPHALT?0xff101214:pattern==Pattern.GRAVEL?0xff080a0b:pattern==Pattern.SAND?0xff17130b:0xff000000);c.drawRect(l,t,r,b,p);
        c.save();c.clipRect(l,t,r,b);
        p.setColor(pattern==Pattern.NATIVE_SOIL?0xff454b4d:pattern==Pattern.BACKFILL?0xff929292:pattern==Pattern.SAND?0xffc7ad78:0xffa4aaad);p.setStrokeWidth(Math.max(0.7f,d*.65f));
        boolean asphalt=pattern==Pattern.ASPHALT;
        boolean nativeSoil=pattern==Pattern.NATIVE_SOIL;
        boolean gravel=pattern==Pattern.GRAVEL;
        if(asphalt||nativeSoil){
            float step=(nativeSoil?15:6f)*d;
            for(float k=(float)Math.floor((l+t)/step)*step;k<r+b;k+=step)c.drawLine(k-b,b,k-t,t,p);
            if(asphalt)for(float k=(float)Math.floor((l-b)/step)*step;k<r-t;k+=step)c.drawLine(k+b,b,k+t,t,p);
        }else{
            if(pattern==Pattern.BACKFILL){
                p.setColor(0xff565656);
                float hatch=14*d;for(float k=(float)Math.floor((l+t)/hatch)*hatch;k<r+b;k+=hatch)c.drawLine(k-b,b,k-t,t,p);
                p.setColor(0xffa3a3a3);
            }
            float step=(gravel?8f:pattern==Pattern.SAND?4f:7f)*d;
            for(int row=(int)Math.floor(t/step); row*step<b;row++)for(int col=(int)Math.floor(l/step);col*step<r;col++){
                float x=(col+.20f+((row*7+col*3)%5)*.11f)*step;
                float y=(row+.20f+((row*3+col*7)%5)*.11f)*step;
                if(gravel){p.setStyle(Paint.Style.STROKE);android.graphics.Path stone=new android.graphics.Path();stone.moveTo(x,y+step*.20f);stone.lineTo(x+step*.18f,y);stone.lineTo(x+step*.47f,y+step*.08f);stone.lineTo(x+step*.55f,y+step*.30f);stone.lineTo(x+step*.24f,y+step*.43f);stone.close();c.drawPath(stone,p);}
                else{p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,Math.max(.5f,d*.42f),p);}
            }
        }
        p.setStyle(Paint.Style.FILL);c.restore();
    }
}
