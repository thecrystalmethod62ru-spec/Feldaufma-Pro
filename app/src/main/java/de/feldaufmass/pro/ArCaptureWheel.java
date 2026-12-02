package de.feldaufmass.pro;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/** Categories below the center, actions above. No action on category selection. */
final class ArCaptureWheel extends View {
    private final Paint p=new Paint(3);
    private final float d;
    private final String[] categories;
    private final RadialMenu.Action[][] actions;
    private int category,selected=-1;
    private float cx,cy,r,inner,anchorX,anchorY;
    private FrameLayout host;
    private boolean closing, moved;
    private final java.util.function.IntConsumer remember;
    private ArCaptureWheel(View anchor,String[] names,RadialMenu.Action[][] actions,int initial,java.util.function.IntConsumer remember){
        super(anchor.getContext());d=getResources().getDisplayMetrics().density;
        categories=names;this.actions=actions;category=Math.max(0,Math.min(names.length-1,initial));this.remember=remember;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    static ArCaptureWheel show(View anchor,String[] names,RadialMenu.Action[][] actions,int initial,java.util.function.IntConsumer remember){
        View content=anchor.getRootView().findViewById(android.R.id.content);
        if(!(content instanceof FrameLayout)||!anchor.isAttachedToWindow())return null;
        ArCaptureWheel wheel=new ArCaptureWheel(anchor,names,actions,initial,remember);
        wheel.host=(FrameLayout)content;
        int[] a=new int[2],b=new int[2];anchor.getLocationOnScreen(a);wheel.host.getLocationOnScreen(b);
        wheel.anchorX=a[0]-b[0]+anchor.getWidth()/2f;wheel.anchorY=a[1]-b[1]+anchor.getHeight()/2f;
        wheel.host.addView(wheel,new FrameLayout.LayoutParams(-1,-1));wheel.bringToFront();
        wheel.setAlpha(0f);wheel.animate().alpha(1f).setDuration(140).start();
        return wheel;
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        r=Math.min(108*d,Math.min(w,h)/2f-8*d);inner=r*.33f;
        cx=Math.max(r+8*d,Math.min(w-r-8*d,anchorX));
        cy=Math.max(r+8*d,Math.min(h-r-8*d,anchorY));
    }
    private void update(float x,float y){
        float dx=x-cx,dy=y-cy;double length=Math.hypot(dx,dy);
        selected=-1;
        if(length<inner){invalidate();return;}
        double angle=Math.toDegrees(Math.atan2(dy,dx));
        if(dy>=0){
            int next=Math.min(categories.length-1,(int)((180-angle)/180*categories.length));
            if(next>=0&&next!=category){category=next;remember.accept(category);performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);}
        }else{
            int count=actions[category].length;
            selected=Math.max(0,Math.min(count-1,(int)((angle+180)/180*count)));
        }
        invalidate();
    }
    void forward(View source,MotionEvent event){
        if(closing)return;
        int a=event.getActionMasked();
        int[] x=new int[2],y=new int[2];source.getLocationOnScreen(x);getLocationOnScreen(y);
        float px=event.getX()+x[0]-y[0],py=event.getY()+x[1]-y[1];
        if(a==MotionEvent.ACTION_MOVE){moved=true;update(px,py);}
        else if(a==MotionEvent.ACTION_UP){if(moved)update(px,py);finish(moved&&selected>=0?actions[category][selected].run:null);}
        else if(a==MotionEvent.ACTION_CANCEL||a==MotionEvent.ACTION_POINTER_DOWN)finish(null);
    }
    void finish(Runnable action){
        if(closing)return;closing=true;
        animate().cancel();animate().alpha(0f).setDuration(160).withEndAction(()->{
            boolean attached=isAttachedToWindow();
            if(host!=null){host.removeView(this);host=null;}
            if(attached&&action!=null)action.run();
        }).start();
    }
    private void wedge(Canvas c,float start,float sweep,String icon,String label,boolean highlight,boolean active){
        Path path=new Path();
        path.arcTo(new RectF(cx-r,cy-r,cx+r,cy+r),start,sweep,true);
        path.arcTo(new RectF(cx-inner,cy-inner,cx+inner,cy+inner),start+sweep,-sweep,false);path.close();
        p.setStyle(Paint.Style.FILL);p.setColor(0xbb0b1113);c.drawPath(path,p);
        if(highlight){p.setColor(0x8835b7aa);c.drawPath(path,p);}
        double a=Math.toRadians(start+sweep/2);
        float x=cx+(float)Math.cos(a)*r*.69f,y=cy+(float)Math.sin(a)*r*.69f;
        p.setTextAlign(Paint.Align.CENTER);p.setColor(highlight||active?0xff28d5c7:0xffe6eeee);p.setTextSize(17*d);c.drawText(icon,x,y-3*d,p);
        p.setTextSize(9*d);float max=2*r*.67f*(float)Math.sin(Math.toRadians(sweep/2))*.93f;
        if(p.measureText(label)>max)p.setTextSize(p.getTextSize()*max/p.measureText(label));
        c.drawText(label,x,y+10*d,p);
    }
    @Override protected void onDraw(Canvas c){
        if(r<=0)return;
        RadialMenu.Action[] current=actions[category];float sweep=180f/current.length;
        for(int i=0;i<current.length;i++)wedge(c,-180+i*sweep,sweep,current[i].icon,current[i].label,i==selected,false);
        sweep=180f/categories.length;
        for(int i=0;i<categories.length;i++)wedge(c,180-(i+1)*sweep,sweep,new String[]{"⊔","◎","◇"}[i],categories[i],false,i==category);
        p.setStyle(Paint.Style.FILL);p.setColor(0xdd102326);c.drawCircle(cx,cy,inner,p);
        p.setColor(0xff28d5c7);p.setStrokeWidth(1.5f*d);p.setStyle(Paint.Style.STROKE);c.drawCircle(cx,cy,inner,p);
        c.drawLine(cx-10*d,cy,cx+10*d,cy,p);c.drawLine(cx,cy-10*d,cx,cy+10*d,p);
    }
}
