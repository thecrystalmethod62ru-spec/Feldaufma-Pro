package de.feldaufmass.pro;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Material rendering independent of pipe geometry and touch handling. */
final class ProfileMaterialRenderer {
    enum Pattern { ASPHALT, GRAVEL, BACKFILL, NATIVE_SOIL, SAND }
    private ProfileMaterialRenderer(){}
    static Pattern patternForMaterial(String material){
        String name=material.toLowerCase(java.util.Locale.ROOT);
        if(name.contains("asphalt")||name.equals("deckschicht"))return Pattern.ASPHALT;
        if(name.contains("sand")||name.equals("bettung"))return Pattern.SAND;
        if(name.contains("schotter")||name.contains("kies")||name.contains("frostschutz")||name.contains("tragschicht")||name.contains("recycling"))return Pattern.GRAVEL;
        if(name.equals("anstehender boden")||name.equals("bestandsboden"))return Pattern.NATIVE_SOIL;
        return Pattern.BACKFILL;
    }
    /** Quiet contextual texture outside the excavation; not an inferred soil classification. */
    static void drawGroundContext(Canvas c,Paint p,int viewWidth,int viewHeight,float d,float l,float t,float r,float b){
        l=Math.max(0,l);t=Math.max(0,t);r=Math.min(viewWidth,r);b=Math.min(viewHeight,b);
        if(r<=l||b<=t)return;
        c.save();c.clipRect(l,t,r,b);
        p.setStyle(Paint.Style.FILL);p.setColor(0xff000000);c.drawRect(l,t,r,b,p);
        float step=19*d;
        p.setStyle(Paint.Style.STROKE);p.setColor(0xff626262);p.setStrokeWidth(Math.max(.5f,.6f*d));
        for(float k=(float)Math.floor((l+t)/step)*step;k<r+b;k+=step)c.drawLine(k-b,b,k-t,t,p);
        p.setStyle(Paint.Style.FILL);c.restore();
    }

    static void draw(Canvas c,Paint p,int viewWidth,int viewHeight,float d,float l,float t,float r,float b,Pattern pattern){
        l=Math.max(0,l);t=Math.max(0,t);r=Math.min(viewWidth,r);b=Math.min(viewHeight,b);
        if(r<=l||b<=t)return;
        p.setStyle(Paint.Style.FILL);p.setColor(pattern==Pattern.ASPHALT?0xff101214:pattern==Pattern.GRAVEL?0xff080a0b:pattern==Pattern.SAND?0xff080704:0xff000000);c.drawRect(l,t,r,b,p);
        c.save();c.clipRect(l,t,r,b);
        p.setColor(pattern==Pattern.NATIVE_SOIL?0xff626262:pattern==Pattern.BACKFILL?0xff929292:pattern==Pattern.SAND?0xffd5bd8c:0xffa4aaad);p.setStrokeWidth(Math.max(0.7f,d*.65f));
        boolean asphalt=pattern==Pattern.ASPHALT;
        boolean nativeSoil=pattern==Pattern.NATIVE_SOIL;
        boolean gravel=pattern==Pattern.GRAVEL;
        if(asphalt||nativeSoil){
            float step=(nativeSoil?19:6f)*d;
            for(float k=(float)Math.floor((l+t)/step)*step;k<r+b;k+=step)c.drawLine(k-b,b,k-t,t,p);
            if(asphalt)for(float k=(float)Math.floor((l-b)/step)*step;k<r-t;k+=step)c.drawLine(k+b,b,k+t,t,p);
        }else{
            if(pattern==Pattern.BACKFILL){
                p.setColor(0xff777777);
                float hatch=9*d;for(float k=(float)Math.floor((l+t)/hatch)*hatch;k<r+b;k+=hatch)c.drawLine(k-b,b,k-t,t,p);
                p.setColor(0xffc8c8c8);
            }
            float step=(gravel?8f:pattern==Pattern.SAND?2.5f:5f)*d;
            for(int row=(int)Math.floor(t/step); row*step<b;row++)for(int col=(int)Math.floor(l/step);col*step<r;col++){
                int hash=(row*73856093)^(col*19349663);hash^=hash>>>13;hash*=1274126177;
                float x=(col+.12f+((hash>>>8)&255)/255f*.76f)*step;
                float y=(row+.12f+((hash>>>16)&255)/255f*.76f)*step;
                if(gravel){p.setStyle(Paint.Style.STROKE);android.graphics.Path stone=new android.graphics.Path();stone.moveTo(x,y+step*.20f);stone.lineTo(x+step*.18f,y);stone.lineTo(x+step*.47f,y+step*.08f);stone.lineTo(x+step*.55f,y+step*.30f);stone.lineTo(x+step*.24f,y+step*.43f);stone.close();c.drawPath(stone,p);}
                else{p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,Math.max(.45f,d*(.32f+((hash>>>24)&7)*.035f)),p);}
            }
        }
        p.setStyle(Paint.Style.FILL);c.restore();
    }
    /** Narrow herringbone-pattern band outside the actual excavation outline. */
    static void drawExcavationEdge(Canvas c,Paint p,android.graphics.Path outline,float d,float top,float bottom,int width,int height){
        Paint bandPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        bandPaint.setStyle(Paint.Style.STROKE);bandPaint.setStrokeWidth(16*d);
        android.graphics.Path band=new android.graphics.Path();
        bandPaint.getFillPath(outline,band);
        band.op(outline,android.graphics.Path.Op.DIFFERENCE);
        c.save();c.clipRect(0,top,width,Math.min(height,bottom+8*d));c.clipPath(band);
        bandPaint.setStyle(Paint.Style.STROKE);bandPaint.setStrokeWidth(Math.max(.5f,.55f*d));bandPaint.setColor(0xff777777);
        // Two 2:1 rectangles tile the plane on the (2,2), (1,-1) lattice.
        // Clip the paving-style texture to the exterior band only.
        bandPaint.setStyle(Paint.Style.FILL);bandPaint.setColor(0xff000000);
        c.drawRect(0,top,width,Math.min(height,bottom+8*d),bandPaint);
        bandPaint.setStyle(Paint.Style.STROKE);bandPaint.setColor(0xff999999);
        float unit=5*d;
        // Rotate the tile lattice, not the excavation clipping path.
        c.rotate(45);
        android.graphics.Rect bounds=c.getClipBounds();
        int iMin=(int)Math.floor((bounds.left+bounds.top)/(4*unit))-2;
        int iMax=(int)Math.ceil((bounds.right+bounds.bottom)/(4*unit))+2;
        int jMin=(int)Math.floor((bounds.left-bounds.bottom)/(2*unit))-2;
        int jMax=(int)Math.ceil((bounds.right-bounds.top)/(2*unit))+2;
        // Each lattice cell contains four unit squares with distinct (x+y) mod 4.
        // This keeps adjacent rectangles edge-to-edge without overlapping interiors.
        for(int i=iMin;i<=iMax;i++)for(int j=jMin;j<=jMax;j++){
            float x=(2*i+j)*unit,y=(2*i-j)*unit;
            c.drawRect(x,y,x+2*unit,y+unit,bandPaint);
            c.drawRect(x+2*unit,y,x+3*unit,y+2*unit,bandPaint);
        }
        c.restore();
    }
}
