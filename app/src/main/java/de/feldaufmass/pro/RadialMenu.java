package de.feldaufmass.pro;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.PointF;
import android.view.View;
import android.view.MotionEvent;
import android.animation.ValueAnimator;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.animation.DecelerateInterpolator;

/** Non-destructive overlay; actions execute only after explicit sector selection. */
final class RadialMenu extends View {
 static final class Action {
  final String icon,label; final Runnable run;
  Action(String icon,String label,Runnable run){this.icon=icon;this.label=label;this.run=run;}
 }
 private final Action[] actions;
 private final Paint p=new Paint(3);
 private final float d;
 private android.view.ViewGroup overlayHost;
 private void dismiss(){if(overlayHost!=null){overlayHost.removeView(this);overlayHost=null;}if(active==this)active=null;}
 @Override protected void onDetachedFromWindow(){if(active==this)active=null;super.onDetachedFromWindow();}
 static final long HOLD_MS=1000L;
 private static final long OPEN_MS=140L,CLOSE_MS=160L,COLOR_MS=120L;
 private float cx,cy,r,inner,anchorX,anchorY;
 private float fingerX,fingerY,visibility=0f;
 private final float[] highlights;
 private ValueAnimator transition;
 private long lastFrame;
 private boolean closing,hasDirection;
 private void updateFinger(float x,float y){fingerX=x;fingerY=y;hasDirection=true;selected=directionSector(x,y);invalidate();}
 private void animateVisibility(float target,long duration,Runnable done){
  if(transition!=null)transition.cancel();
  transition=ValueAnimator.ofFloat(visibility,target);transition.setDuration(duration);transition.setInterpolator(new DecelerateInterpolator());
  transition.addUpdateListener(a->{visibility=(float)a.getAnimatedValue();invalidate();});
  transition.addListener(new android.animation.AnimatorListenerAdapter(){boolean cancelled;@Override public void onAnimationCancel(android.animation.Animator a){cancelled=true;}@Override public void onAnimationEnd(android.animation.Animator a){if(!cancelled&&done!=null)done.run();}});transition.start();
 }
 private void finish(int index){if(closing)return;closing=true;Runnable action=index>=0?actions[index].run:null;animateVisibility(0f,CLOSE_MS,()->{boolean attached=isAttachedToWindow();dismiss();if(attached&&action!=null)action.run();});}
 private static int mix(int a,int b,float t){t=Math.max(0,Math.min(1,t));return android.graphics.Color.rgb(Math.round(android.graphics.Color.red(a)+(android.graphics.Color.red(b)-android.graphics.Color.red(a))*t),Math.round(android.graphics.Color.green(a)+(android.graphics.Color.green(b)-android.graphics.Color.green(a))*t),Math.round(android.graphics.Color.blue(a)+(android.graphics.Color.blue(b)-android.graphics.Color.blue(a))*t));}
 private int selected=-1;
 private boolean touchStarted;
 private String centerSymbol="";
 private static RadialMenu active;
 static boolean isOpen(){return active!=null;}
 static boolean forwardHold(View source,MotionEvent event){
  RadialMenu wheel=active;if(wheel==null)return false;
  int action=event.getActionMasked();int[] a=new int[2],b=new int[2];source.getLocationOnScreen(a);wheel.getLocationOnScreen(b);
  float x=event.getX()+a[0]-b[0],y=event.getY()+a[1]-b[1];
  if(wheel.closing)return true;
  if(action==MotionEvent.ACTION_MOVE){wheel.updateFinger(x,y);}
  else if(action==MotionEvent.ACTION_UP){int i=wheel.hasDirection?wheel.directionSector(x,y):-1;wheel.finish(i);}
  else if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN)wheel.finish(-1);
  return true;
 }
 private RadialMenu(View anchor,Action[] actions){
  super(anchor.getContext());this.actions=actions;this.highlights=new float[actions.length];
  d=getResources().getDisplayMetrics().density;
  setContentDescription("Radialmenü: "+android.text.TextUtils.join(", ",java.util.Arrays.stream(actions).map(a->a.label.replace('\n',' ')).toArray(String[]::new)));
 }
 static void show(View anchor,PointF local,Action... actions){
  showWithSymbol(anchor,local,"",actions);
 }
 static void showWithSymbol(View anchor,PointF local,String symbol,Action... actions){
  if(actions.length==0||!anchor.isAttachedToWindow())return;
  if(active!=null)active.dismiss();
  View root=anchor.getRootView();
  int[] a=new int[2],b=new int[2];anchor.getLocationOnScreen(a);root.getLocationOnScreen(b);
  // Attach to the dialog's own content hierarchy, not a second Android window.
  View content=root.findViewById(android.R.id.content);
  android.view.ViewGroup host=content instanceof android.widget.FrameLayout?(android.view.ViewGroup)content:root instanceof android.widget.FrameLayout?(android.view.ViewGroup)root:null;
  if(host==null){android.widget.Toast.makeText(anchor.getContext(),"Radialmenü: Fenster nicht verfügbar.",android.widget.Toast.LENGTH_SHORT).show();return;}
  RadialMenu wheel=new RadialMenu(anchor,actions);
  wheel.centerSymbol=symbol==null?"":symbol;
  int[] location=new int[2];host.getLocationOnScreen(location);
  wheel.anchorX=a[0]+local.x-location[0];wheel.anchorY=a[1]+local.y-location[1];
  wheel.overlayHost=host;active=wheel;
  host.addView(wheel,new android.widget.FrameLayout.LayoutParams(-1,-1));
  wheel.bringToFront();
  wheel.animateVisibility(1f,OPEN_MS,null);
 }

 @Override protected void onSizeChanged(int w,int h,int ow,int oh){positionWheel(w,h);}
 private void positionWheel(int w,int h){
  r=Math.min(106*d,Math.min(w,h)/2f-4*d);inner=r*.27f;
  cx=Math.max(r+4*d,Math.min(w-r-4*d,anchorX));cy=Math.max(r+4*d,Math.min(h-r-4*d,anchorY));
 }
 @Override protected void onDraw(Canvas c){
  if(r<=0||visibility<=0)return;
  long now=android.os.SystemClock.uptimeMillis();float dt=lastFrame==0?16:Math.min(32,now-lastFrame);lastFrame=now;
  boolean animating=false;
  for(int i=0;i<highlights.length;i++){float target=i==selected&&!closing&&actions[i].run!=null?1:0;float diff=target-highlights[i];float step=dt/COLOR_MS;highlights[i]+=Math.copySign(Math.min(Math.abs(diff),step),diff);if(Math.abs(target-highlights[i])>.001f)animating=true;}
  if(animating)postInvalidateOnAnimation();
  int layer=c.saveLayerAlpha(cx-r-4*d,cy-r-4*d,cx+r+4*d,cy+r+4*d,Math.round(255*visibility));
  c.scale(.95f+.05f*visibility,.95f+.05f*visibility,cx,cy);
  float sweep=360f/actions.length;
  RectF outer=new RectF(cx-r,cy-r,cx+r,cy+r),in=new RectF(cx-inner,cy-inner,cx+inner,cy+inner);
  for(int i=0;i<actions.length;i++){
   float start=-90-sweep/2+i*sweep;
   Path sector=new Path();sector.arcTo(outer,start,sweep,true);sector.arcTo(in,start+sweep,-sweep,false);sector.close();
   p.setStyle(Paint.Style.FILL);p.setColor(actions[i].run==null?0x88111415:0x660b1113);c.drawPath(sector,p);
   if(hasDirection&&selected>=0&&actions[i].run!=null){
    float dx=fingerX-cx,dy=fingerY-cy;float dist=(float)Math.hypot(dx,dy);float k=dist>r?r/dist:1;
    p.setShader(new RadialGradient(cx+dx*k,cy+dy*k,Math.max(1,r*.58f),new int[]{0x6640e0d0,0x221db6ac,0x001db6ac},new float[]{0,.48f,1},Shader.TileMode.CLAMP));c.drawPath(sector,p);p.setShader(null);
   }
   p.setStyle(Paint.Style.STROKE);p.setColor(0xff26736e);p.setStrokeWidth(.65f*d);c.drawPath(sector,p);
   double angle=Math.toRadians(-90+i*sweep);
   float x=cx+(float)Math.cos(angle)*r*.69f,y=cy+(float)Math.sin(angle)*r*.69f;
   p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setColor(actions[i].run==null?0xff697777:mix(0xffe6eeee,0xff35e4d3,highlights[i]));p.setTextSize(17*d);c.drawText(actions[i].icon,x,y-3*d,p);
   String[] lines=actions[i].label.split("\\n");p.setTextSize(9*d);
   float maxWidth=2*r*.65f*(float)Math.sin(Math.PI/actions.length)*.90f;
   for(String line:lines){float width=p.measureText(line);if(width>maxWidth)p.setTextSize(p.getTextSize()*maxWidth/width);}
   for(int j=0;j<lines.length;j++)c.drawText(lines[j],x,y+9*d+j*10*d,p);
  }
  p.setStyle(Paint.Style.FILL);p.setColor(0x88080c0e);c.drawCircle(cx,cy,inner,p);
  p.setColor(0xff26736e);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.65f*d);c.drawCircle(cx,cy,inner,p);
  p.setColor(0xffb5c5c5);p.setStrokeWidth(1.5f*d);
  if(centerSymbol.isEmpty()||"○".equals(centerSymbol))c.drawCircle(cx,cy,inner*.40f,p);
  else{p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(inner*.85f);c.drawText(centerSymbol,cx,cy-(p.ascent()+p.descent())/2,p);}
  c.restoreToCount(layer);
 }

 private int sector(float x,float y){
  if(Math.hypot(x-cx,y-cy)>r)return -1;
  return directionSector(x,y);
 }
 // Directional drag selection extends beyond the visible wheel; the center is a neutral zone.
 private int directionSector(float x,float y){
  double dx=x-cx,dy=y-cy,dist=Math.hypot(dx,dy);if(r<=0||dist<inner)return -1;
  double sweep=360.0/actions.length,angle=(Math.toDegrees(Math.atan2(dy,dx))+90+sweep/2+360)%360;
  return (int)(angle/sweep);
 }
 @Override public boolean onTouchEvent(MotionEvent e){
  if(closing)return true;
  switch(e.getActionMasked()){
   case MotionEvent.ACTION_DOWN:touchStarted=true;updateFinger(e.getX(),e.getY());selected=sector(e.getX(),e.getY());return true;
   case MotionEvent.ACTION_MOVE:if(touchStarted)updateFinger(e.getX(),e.getY());return true;
   case MotionEvent.ACTION_UP:if(!touchStarted)return true;touchStarted=false;int i=selected>=0?directionSector(e.getX(),e.getY()):sector(e.getX(),e.getY());if(i>=0&&actions[i].run!=null)performClick();finish(i);return true;
   case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_POINTER_DOWN:touchStarted=false;finish(-1);return true;
   default:return true;
  }
 }

 @Override public boolean performClick(){super.performClick();return true;}
}
