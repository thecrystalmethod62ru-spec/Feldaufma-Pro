package de.feldaufmass.pro;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import java.util.ArrayList;
import java.util.List;

/** Dimension lines and collision-aware annotation placement. */
final class ProfileDimensionRenderer {
 private final Paint p;
 private static final android.graphics.Typeface CAD_FONT=android.graphics.Typeface.create("monospace",android.graphics.Typeface.NORMAL);
 private final List<RectF> dimensionLabels=new ArrayList<>();
 private float density;
 private int width,height;
 private boolean interactive;
 private int sequence,active=-1;
 private float initialOffset;
 private final java.util.Map<Integer,Float> offsets=new java.util.HashMap<>();
 private final List<DimensionHit> hits=new ArrayList<>();
 private static final class DimensionHit {
  final int id; final boolean vertical; final RectF bounds;
  DimensionHit(int id,boolean vertical,RectF bounds){this.id=id;this.vertical=vertical;this.bounds=bounds;}
 }
 void setInteractive(boolean value){interactive=value;}
 int hit(float x,float y){if(!interactive)return -1;for(int i=hits.size()-1;i>=0;i--)if(hits.get(i).bounds.contains(x,y))return hits.get(i).id;return -1;}
 void startDrag(int id){active=id;initialOffset=offsets.getOrDefault(id,0f);}
 void drag(float dx,float dy){for(DimensionHit h:hits)if(h.id==active){offsets.put(active,initialOffset+(h.vertical?dx:dy)/density);return;}}
 void finishDrag(boolean cancel){if(cancel&&active>=0)offsets.put(active,initialOffset);active=-1;}
 String positions(){org.json.JSONObject json=new org.json.JSONObject();for(java.util.Map.Entry<Integer,Float> e:offsets.entrySet())try{json.put(String.valueOf(e.getKey()),e.getValue());}catch(org.json.JSONException ignored){}return json.toString();}
 void restorePositions(String value){offsets.clear();active=-1;try{org.json.JSONObject json=new org.json.JSONObject(value);java.util.Iterator<String> keys=json.keys();while(keys.hasNext()){String k=keys.next();float v=(float)json.getDouble(k);if(Float.isFinite(v))offsets.put(Integer.parseInt(k),v);}}catch(Exception ignored){}}

 ProfileDimensionRenderer(Paint paint){p=paint;}
 void begin(int width,int height,float density){
  this.width=width;this.height=height;this.density=density;dimensionLabels.clear();hits.clear();sequence=0;
 }
    void dimension(Canvas c,float x1,float y1,float x2,float y2,double metres){
        android.graphics.Typeface previousFont=p.getTypeface();float previousSize=p.getTextSize();
        p.setTypeface(CAD_FONT);p.setTextSize(Math.max(previousSize,11*density));
        try{
        int id=sequence++;
        boolean vertical=Math.abs(x2-x1)<.5f&&Math.abs(y2-y1)>.5f;
        boolean horizontal=Math.abs(y2-y1)<.5f&&Math.abs(x2-x1)>.5f;
        int color=active==id?0xff28d5c7:metres<0?0xffff8a80:0xffeeeeee;
        float d=density;
        float oldX1=x1,oldY1=y1,oldX2=x2,oldY2=y2;
        if(interactive&&(vertical||horizontal)){
            float shift=offsets.getOrDefault(id,0f)*d;
            if(vertical){float next=Math.max(18*d,Math.min(width-18*d,x1+shift));x1=x2=next;}
            else{float next=Math.max(18*d,Math.min(height-18*d,y1+shift));y1=y2=next;}
            p.setColor(color);p.setStrokeWidth(.65f*d);
            c.drawLine(oldX1,oldY1,x1,y1,p);c.drawLine(oldX2,oldY2,x2,y2,p);
            RectF hit=new RectF(Math.min(x1,x2)-9*d,Math.min(y1,y2)-9*d,Math.max(x1,x2)+9*d,Math.max(y1,y2)+9*d);
            hits.add(new DimensionHit(id,vertical,hit));
        }
        // A dark underlay keeps dimensions readable over dense material hatches.
        p.setColor(0xff000000);
        p.setStrokeWidth(2.4f*d);
        c.drawLine(x1,y1,x2,y2,p);
        p.setColor(color);
        p.setStrokeWidth(Math.max(.6f,.65f*d));
        c.drawLine(x1,y1,x2,y2,p);
        double length=Math.hypot(x2-x1,y2-y1);
        if(length>0){
            float tick=(float)Math.min(2.6*d,length/8);
            float nx=(float)(-(y2-y1)/length*tick),ny=(float)((x2-x1)/length*tick);
            float arrow=(float)Math.min(8*d,length/3);
            float ux=(float)((x2-x1)/length*arrow),uy=(float)((y2-y1)/length*arrow);
            c.drawLine(x1,y1,x1+ux+nx,y1+uy+ny,p);c.drawLine(x1,y1,x1+ux-nx,y1+uy-ny,p);
            c.drawLine(x2,y2,x2-ux+nx,y2-uy+ny,p);c.drawLine(x2,y2,x2-ux-nx,y2-uy-ny,p);
        }
        String label=String.format(java.util.Locale.GERMANY,"%.3f m",metres);
        float textWidth=p.measureText(label), textHeight=p.getTextSize();
        if(vertical){
            float tx=x1-5*d,ty=(y1+y2)/2;
            if(tx-textHeight<2*d)tx=x1+textHeight+5*d;
            ty=Math.max(textWidth/2+3*d,Math.min(height-textWidth/2-3*d,ty));
            RectF rotated=new RectF(tx-textHeight-2*d,ty-textWidth/2-2*d,tx+2*d,ty+textWidth/2+2*d);
            dimensionLabels.add(rotated);
            if(interactive&&!hits.isEmpty()&&hits.get(hits.size()-1).id==id)hits.get(hits.size()-1).bounds.union(rotated);
            c.save();c.translate(tx,ty);c.rotate(-90);
            p.setStyle(Paint.Style.FILL);p.setColor(0xff000000);c.drawRect(-textWidth/2-2*d,-textHeight,textWidth/2+2*d,2*d,p);
            p.setColor(color);c.drawText(label,-textWidth/2,0,p);c.restore();return;
        }
        float originalX=(x1+x2-textWidth)/2,originalY=(y1+y2)/2-6*d;
        RectF slot=findLabelSlot(originalX,originalY,textWidth,textHeight);
        if(slot==null)return; // Keep dimension geometry rather than paint overlapping text.
        float x=slot.left+3*d,y=slot.top+textHeight;
        dimensionLabels.add(slot);
        if(interactive&&!hits.isEmpty()&&hits.get(hits.size()-1).id==id)hits.get(hits.size()-1).bounds.union(slot);
        if(Math.abs(y-originalY)>2*d||Math.abs(x-originalX)>2*d){
            p.setColor(color);p.setStrokeWidth(Math.max(.6f,.65f*d));
            c.drawLine((x1+x2)/2,(y1+y2)/2,x+textWidth/2,y-textHeight/2,p);
        }
        p.setStyle(Paint.Style.FILL);p.setColor(0xff000000);c.drawRect(x-2*d,y-p.getTextSize(),x+p.measureText(label)+2*d,y+2*d,p);
        p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawText(label,x,y,p);
        }finally{p.setTypeface(previousFont);p.setTextSize(previousSize);}
    }
    void drawLabel(Canvas c,String label,float x,float y,int color){
        drawLabelInternal(c,label,x,y,color,Float.NaN,Float.NaN);
    }
    void leader(Canvas c,String label,float anchorX,float anchorY,float x,float y,int color){
        drawLabelInternal(c,label,x,y,color,anchorX,anchorY);
    }
    /** Prefer the requested column; use neighboring columns only when necessary. */
    private RectF findLabelSlot(float x,float y,float w,float h){
        float d=density,minX=4*d,maxX=width-w-4*d,minY=h+4*d,maxY=height-4*d;
        if(maxX<minX||maxY<minY)return null;
        float originX=Math.max(minX,Math.min(x,maxX)),originY=Math.max(minY,Math.min(y,maxY));
        int rows=(int)Math.ceil((maxY-minY)/(h+8*d))+1;
        int columns=(int)Math.ceil((maxX-minX)/Math.max(w+8*d,12*d))+1;
        for(int col=0;col<=2*columns;col++){
            int ring=(col+1)/2;
            float xx=Math.max(minX,Math.min(originX+(col%2==1?-1:1)*ring*Math.max(w+8*d,12*d),maxX));
            for(int row=0;row<=2*rows;row++){
                int level=(row+1)/2;
                float yy=Math.max(minY,Math.min(originY+(row%2==1?-1:1)*level*(h+8*d),maxY));
                RectF candidate=new RectF(xx-3*d,yy-h,xx+w+3*d,yy+3*d);
                boolean free=true;
                for(RectF other:dimensionLabels){if(RectF.intersects(candidate,other)){free=false;break;}}
                if(free)return candidate;
            }
        }
        return null;
    }
    private void drawLabelInternal(Canvas c,String label,float x,float y,int color,float anchorX,float anchorY){
        android.graphics.Typeface previousFont=p.getTypeface();float previousSize=p.getTextSize();
        p.setTypeface(CAD_FONT);p.setTextSize(Math.max(previousSize,10*density));
        try{
        float d=density,w=p.measureText(label),h=p.getTextSize();
        RectF bounds=findLabelSlot(x,y,w,h);
        if(bounds==null)return;
        x=bounds.left+3*d;y=bounds.top+h;
        dimensionLabels.add(bounds);
        Paint.Style previous=p.getStyle();float stroke=p.getStrokeWidth();
        if(Float.isFinite(anchorX)&&Float.isFinite(anchorY)){
            float endX=anchorX<x+w/2?x-3*d:x+w+3*d;
            float endY=y-h/2;
            float elbow=endX+(anchorX<endX?-10*d:10*d);
            p.setStyle(Paint.Style.FILL);p.setColor(0xff000000);p.setStrokeWidth(2.5f*d);
            c.drawLine(anchorX,anchorY,elbow,endY,p);c.drawLine(elbow,endY,endX,endY,p);
            p.setColor(color);p.setStrokeWidth(Math.max(0.7f,d*.7f));
            c.drawLine(anchorX,anchorY,elbow,endY,p);c.drawLine(elbow,endY,endX,endY,p);c.drawCircle(anchorX,anchorY,.8f*d,p);
        }
        p.setStyle(Paint.Style.FILL);p.setColor(0xff000000);c.drawRect(x-2*d,y-h,x+w+2*d,y+2*d,p);
        p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawText(label,x,y,p);
        p.setStyle(previous);p.setStrokeWidth(stroke);
        }finally{p.setTypeface(previousFont);p.setTextSize(previousSize);}
    }
}
