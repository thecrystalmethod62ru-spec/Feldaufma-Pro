package de.feldaufmass.pro;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.PointF;
import android.view.View;
import android.view.MotionEvent;
import android.widget.PopupWindow;

/** Non-destructive overlay; actions execute only after explicit sector selection. */
final class RadialMenu extends View {
 static final class Action {
  final String icon,label; final Runnable run;
  Action(String icon,String label,Runnable run){this.icon=icon;this.label=label;this.run=run;}
 }
 private final Action[] actions;
 private final Paint p=new Paint(3);
 private final float d;
 private final PopupWindow popup;
 private float cx,cy,r,inner,anchorX,anchorY;
 private int selected=-1;
 private boolean touchStarted;
 private String centerSymbol="";
 private static RadialMenu active;
 static boolean isOpen(){return active!=null;}
 static boolean forwardHold(View source,MotionEvent event){
  RadialMenu wheel=active;if(wheel==null)return false;
  int action=event.getActionMasked();int[] a=new int[2],b=new int[2];source.getLocationOnScreen(a);wheel.getLocationOnScreen(b);
  float x=event.getX()+a[0]-b[0],y=event.getY()+a[1]-b[1];
  if(action==MotionEvent.ACTION_MOVE){wheel.selected=wheel.directionSector(x,y);wheel.invalidate();}
  else if(action==MotionEvent.ACTION_UP){int i=wheel.directionSector(x,y);if(i>=0&&wheel.selected==i){wheel.popup.dismiss();if(wheel.actions[i].run!=null)wheel.actions[i].run.run();}else{wheel.selected=-1;wheel.invalidate();}}
  else if(action==MotionEvent.ACTION_CANCEL){wheel.selected=-1;wheel.invalidate();}
  else if(action==MotionEvent.ACTION_POINTER_DOWN)wheel.popup.dismiss();
  return true;
 }
 private RadialMenu(View anchor,Action[] actions,PopupWindow popup){
  super(anchor.getContext());this.actions=actions;this.popup=popup;
  d=getResources().getDisplayMetrics().density;
  setContentDescription("Radialmenü: "+android.text.TextUtils.join(", ",java.util.Arrays.stream(actions).map(a->a.label.replace('\n',' ')).toArray(String[]::new)));
 }
 static void show(View anchor,PointF local,Action... actions){
  showWithSymbol(anchor,local,"",actions);
 }
 static void showWithSymbol(View anchor,PointF local,String symbol,Action... actions){
  if(actions.length==0||!anchor.isAttachedToWindow())return;
  if(active!=null)active.popup.dismiss();
  View root=anchor.getRootView();
  int[] a=new int[2],b=new int[2];anchor.getLocationOnScreen(a);root.getLocationOnScreen(b);
  PopupWindow popup=new PopupWindow(root.getWidth(),root.getHeight());
  RadialMenu wheel=new RadialMenu(anchor,actions,popup);
  wheel.centerSymbol=symbol==null?"":symbol;
  wheel.anchorX=a[0]-b[0]+local.x;wheel.anchorY=a[1]-b[1]+local.y;
  popup.setContentView(wheel);popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
  active=wheel;popup.setOnDismissListener(()->{if(active==wheel)active=null;});
  popup.setFocusable(false);popup.setTouchable(true);popup.setOutsideTouchable(false);popup.setElevation(0);popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
  try{
   popup.showAtLocation(root,android.view.Gravity.TOP|android.view.Gravity.LEFT,0,0);
   final float screenX=a[0]+local.x,screenY=a[1]+local.y;
   wheel.post(()->{if(active!=wheel)return;int[] location=new int[2];wheel.getLocationOnScreen(location);wheel.anchorX=screenX-location[0];wheel.anchorY=screenY-location[1];wheel.positionWheel(wheel.getWidth(),wheel.getHeight());wheel.invalidate();});
  }catch(RuntimeException ex){if(active==wheel)active=null;android.widget.Toast.makeText(anchor.getContext(),"Radialmenü konnte nicht geöffnet werden.",android.widget.Toast.LENGTH_SHORT).show();}
 }
 @Override protected void onSizeChanged(int w,int h,int ow,int oh){positionWheel(w,h);}
 private void positionWheel(int w,int h){
  r=Math.min(132*d,Math.min(w,h)/2f-4*d);inner=r*.32f;
  cx=Math.max(r+4*d,Math.min(w-r-4*d,anchorX));cy=Math.max(r+4*d,Math.min(h-r-4*d,anchorY));
 }
 @Override protected void onDraw(Canvas c){
  if(r<=0)return;
  p.setStyle(Paint.Style.STROKE);p.setColor(0xff29d5c7);p.setStrokeWidth(d);c.drawLine(anchorX,anchorY,cx,cy,p);
  float sweep=360f/actions.length;
  RectF outer=new RectF(cx-r,cy-r,cx+r,cy+r),in=new RectF(cx-inner,cy-inner,cx+inner,cy+inner);
  for(int i=0;i<actions.length;i++){
   float start=-90-sweep/2+i*sweep,arc=sweep;
   Path sector=new Path();sector.arcTo(outer,start,arc,true);sector.arcTo(in,start+arc,-arc,false);sector.close();
   p.setStyle(Paint.Style.FILL);p.setColor(actions[i].run==null?0xff15191b:i==selected?0xff164b47:0xff101d20);c.drawPath(sector,p);
   p.setStyle(Paint.Style.STROKE);p.setColor(0xff269f96);p.setStrokeWidth(d);c.drawPath(sector,p);
   double angle=Math.toRadians(-90+i*sweep);
   float x=cx+(float)Math.cos(angle)*r*.69f,y=cy+(float)Math.sin(angle)*r*.69f;
   p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setColor(actions[i].run==null?0xff697777:0xff40d6c7);p.setTextSize(21*d);c.drawText(actions[i].icon,x,y-4*d,p);
   p.setColor(actions[i].run==null?0xff697777:0xffd4e5e3);p.setTextSize(11*d);
   String[] lines=actions[i].label.split("\n");for(int j=0;j<lines.length;j++)c.drawText(lines[j],x,y+11*d+j*12*d,p);
  }
  p.setStyle(Paint.Style.FILL);p.setColor(0xff080c0e);c.drawCircle(cx,cy,inner,p);
  p.setColor(0xff269f96);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(d);c.drawCircle(cx,cy,inner,p);
  p.setColor(0xff29d5c7);p.setStrokeWidth(3*d);
  if(centerSymbol.isEmpty()||"○".equals(centerSymbol))c.drawCircle(cx,cy,inner*.40f,p);
  else{p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(inner*.95f);c.drawText(centerSymbol,cx,cy-(p.ascent()+p.descent())/2,p);}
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
  switch(e.getActionMasked()){
   case MotionEvent.ACTION_DOWN:touchStarted=true;selected=sector(e.getX(),e.getY());invalidate();return true;
   case MotionEvent.ACTION_MOVE:if(touchStarted){selected=directionSector(e.getX(),e.getY());invalidate();}return true;
   case MotionEvent.ACTION_UP:if(!touchStarted)return true;touchStarted=false;int i=selected>=0?directionSector(e.getX(),e.getY()):sector(e.getX(),e.getY());popup.dismiss();if(i>=0&&actions[i].run!=null){performClick();actions[i].run.run();}return true;
   case MotionEvent.ACTION_CANCEL:touchStarted=false;selected=-1;invalidate();return true;
   default:return true;
  }
 }
 @Override public boolean performClick(){super.performClick();return true;}
}
