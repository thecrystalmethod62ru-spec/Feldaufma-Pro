package de.feldaufmass.pro;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PointF;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Schematic plan view. Never changes the underlying route geometry. */
final class RouteOverviewView extends View {
 private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final ArrayList<PointF> points=new ArrayList<>(),screen=new ArrayList<>();
 private final float density;
 private int selected=-1;
 private IntConsumer selection;
 RouteOverviewView(Context context){super(context);density=getResources().getDisplayMetrics().density;setBackgroundColor(0xff080c0e);setContentDescription("Trassenübersicht");}
 void bind(List<RouteSketch.Vertex> vertices,int selected,IntConsumer selection){
  points.clear();for(RouteSketch.Vertex v:vertices)points.add(new PointF(v.point.x,v.point.y));
  this.selected=selected;this.selection=selection;
  setContentDescription(selected<0?"Trassenübersicht":"Trassenübersicht, Abschnitt A"+(selected+1));invalidate();
 }
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);screen.clear();
  float pad=12*density,w=getWidth(),h=getHeight();
  p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(11*density);p.setColor(0xff8a9b9a);
  if(points.size()<2){c.drawText("Keine Trasse",w/2,h/2,p);return;}
  float minX=Float.POSITIVE_INFINITY,minY=minX,maxX=Float.NEGATIVE_INFINITY,maxY=maxX;
  for(PointF q:points){minX=Math.min(minX,q.x);maxX=Math.max(maxX,q.x);minY=Math.min(minY,q.y);maxY=Math.max(maxY,q.y);}
  float dx=maxX-minX,dy=maxY-minY;
  float scale=Math.min(Math.max(1,w-2*pad)/Math.max(dx,0.00001f),Math.max(1,h-2*pad)/Math.max(dy,0.00001f));
  for(PointF q:points)screen.add(new PointF(w/2+(q.x-(minX+maxX)/2)*scale,h/2+(q.y-(minY+maxY)/2)*scale));
  p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(1.7f*density);p.setColor(0xff607b79);
  for(int i=1;i<screen.size();i++){PointF a=screen.get(i-1),b=screen.get(i);c.drawLine(a.x,a.y,b.x,b.y,p);}
  if(selected>=0&&selected+1<screen.size()){PointF a=screen.get(selected),b=screen.get(selected+1);p.setStrokeWidth(3.2f*density);p.setColor(0xff28d5c7);c.drawLine(a.x,a.y,b.x,b.y,p);}
  for(int i=0;i<screen.size();i++){PointF q=screen.get(i);p.setColor(selected>=0&&(i==selected||i==selected+1)?0xff28d5c7:0xff819493);c.drawCircle(q.x,q.y,2.4f*density,p);}
  if(selected>=0&&selected+1<screen.size()){PointF a=screen.get(selected),b=screen.get(selected+1);p.setTextSize(10*density);p.setColor(0xff28d5c7);c.drawText("A"+(selected+1),Math.max(12*density,Math.min(w-12*density,(a.x+b.x)/2)),Math.max(10*density,(a.y+b.y)/2-6*density),p);}
 }
 private float downX,downY;
 @Override public boolean onTouchEvent(MotionEvent e){
  if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downX=e.getX();downY=e.getY();return true;}
  if(e.getActionMasked()==MotionEvent.ACTION_UP){
   if(Math.hypot(e.getX()-downX,e.getY()-downY)>android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop())return true;
   int best=-1;double distance=18*density;
   for(int i=1;i<screen.size();i++){PointF a=screen.get(i-1),b=screen.get(i);double dx=b.x-a.x,dy=b.y-a.y,n=dx*dx+dy*dy;if(n==0)continue;double t=Math.max(0,Math.min(1,((e.getX()-a.x)*dx+(e.getY()-a.y)*dy)/n));double d=Math.hypot(e.getX()-a.x-t*dx,e.getY()-a.y-t*dy);if(d<distance){distance=d;best=i-1;}}
   if(best>=0&&selection!=null){performClick();selection.accept(best);}return true;
  }
  return true;
 }
 @Override public boolean performClick(){super.performClick();return true;}
}
