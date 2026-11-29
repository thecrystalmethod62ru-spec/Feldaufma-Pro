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
 private float zoom=1f,panX=0f,panY=0f;
 private boolean multiTouch,dragging;
 private float lastX,lastY;
 private final android.view.ScaleGestureDetector pinch;
 private final android.view.GestureDetector taps;
 private final ArrayList<List<PointF>> branches=new ArrayList<>();
 private final ArrayList<List<PointF>> branchScreen=new ArrayList<>();
 private String branchWarning="";
 private int selected=-1;
 private IntConsumer selection;
 RouteOverviewView(Context context){
  super(context);density=getResources().getDisplayMetrics().density;setBackgroundColor(android.graphics.Color.TRANSPARENT);setContentDescription("Trassenübersicht");
  pinch=new android.view.ScaleGestureDetector(context,new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener(){
   @Override public boolean onScale(android.view.ScaleGestureDetector detector){
    float next=Math.max(1f,Math.min(6f,zoom*detector.getScaleFactor())),ratio=next/zoom;
    panX=detector.getFocusX()-getWidth()/2f-(detector.getFocusX()-getWidth()/2f-panX)*ratio;
    panY=detector.getFocusY()-getHeight()/2f-(detector.getFocusY()-getHeight()/2f-panY)*ratio;
    zoom=next;clampPan();invalidate();return true;
   }
  });
  taps=new android.view.GestureDetector(context,new android.view.GestureDetector.SimpleOnGestureListener(){
   @Override public boolean onDown(MotionEvent e){return true;}
   @Override public boolean onDoubleTap(MotionEvent e){zoom=1;panX=panY=0;invalidate();return true;}
   @Override public boolean onSingleTapConfirmed(MotionEvent e){selectAt(e.getX(),e.getY());return true;}
  });
 }
 private void clampPan(){
  float maxX=getWidth()*(zoom-1)/2f,maxY=getHeight()*(zoom-1)/2f;
  panX=Math.max(-maxX,Math.min(maxX,panX));panY=Math.max(-maxY,Math.min(maxY,panY));
 }
 @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);clampPan();}

 void bind(List<RouteSketch.Vertex> vertices,int selected,IntConsumer selection){
  ArrayList<PointF> next=new ArrayList<>();for(RouteSketch.Vertex v:vertices)next.add(new PointF(v.point.x,v.point.y));
  if(!points.equals(next)){zoom=1;panX=panY=0;}
  points.clear();points.addAll(next);branches.clear();branchWarning="";this.selected=selected;this.selection=selection;invalidate();
 }
 void bind(RouteSketch route,int selected,IntConsumer selection){
  ArrayList<PointF> next=new ArrayList<>();
  ArrayList<List<PointF>> nextBranches=new ArrayList<>();
  branchWarning="";
  for(RouteSketch.Vertex v:route.vertices)next.add(new PointF(v.point.x,v.point.y));
  try{
   List<RouteBranch> stored=new RouteBranchStore(((android.app.Activity)getContext()).getPreferences(0)).load();
   if(!stored.isEmpty()){
    if(!DxfExport.metricAvailable(route))branchWarning="Abzweige: Maße fehlen";
    else{
     DxfExport model=new DxfExport(new java.io.StringWriter(),route,true);
     for(RouteBranch branch:stored){
      try{
       ArrayList<PointF> line=new ArrayList<>();
       for(double[] q:branch.vertices(model.vertices)){
        if(!Float.isFinite((float)q[0])||!Float.isFinite((float)q[1]))throw new IllegalArgumentException("Koordinaten");
        line.add(new PointF((float)q[0],(float)-q[1]));
       }
       nextBranches.add(line);
      }catch(IllegalArgumentException ex){branchWarning="Abzweige: Lage prüfen";}
     }
     if(!nextBranches.isEmpty()){
      next.clear();for(double[] q:model.vertices)next.add(new PointF((float)q[0],(float)-q[1]));
     }
    }
   }
  }catch(Exception ex){branchWarning="Abzweige: Daten prüfen";}
  boolean geometryChanged=!points.equals(next)||!branches.equals(nextBranches);
  if(geometryChanged){zoom=1;panX=panY=0;}
  points.clear();points.addAll(next);branches.clear();branches.addAll(nextBranches);
  this.selected=selected;this.selection=selection;
  setContentDescription((selected<0?"Trassenübersicht":"Trassenübersicht, Abschnitt A"+(selected+1))+(branchWarning.isEmpty()?"":", "+branchWarning));invalidate();
 }
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);screen.clear();branchScreen.clear();
  float pad=12*density,w=getWidth(),h=getHeight();
  p.setStyle(Paint.Style.FILL);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(11*density);p.setColor(0xff8a9b9a);
  if(points.size()<2){c.drawText("Keine Trasse",w/2,h/2,p);return;}
  float minX=Float.POSITIVE_INFINITY,minY=minX,maxX=Float.NEGATIVE_INFINITY,maxY=maxX;
  for(PointF q:points){minX=Math.min(minX,q.x);maxX=Math.max(maxX,q.x);minY=Math.min(minY,q.y);maxY=Math.max(maxY,q.y);}
  for(List<PointF> line:branches)for(PointF q:line){minX=Math.min(minX,q.x);maxX=Math.max(maxX,q.x);minY=Math.min(minY,q.y);maxY=Math.max(maxY,q.y);}
  float dx=maxX-minX,dy=maxY-minY;
  float scale=Math.min(Math.max(1,w-2*pad)/Math.max(dx,0.00001f),Math.max(1,h-2*pad)/Math.max(dy,0.00001f));
  scale*=zoom;
  for(PointF q:points)screen.add(new PointF(w/2+panX+(q.x-(minX+maxX)/2)*scale,h/2+panY+(q.y-(minY+maxY)/2)*scale));
  p.setStrokeWidth(1.7f*density);p.setColor(0xff607b79);
  for(List<PointF> line:branches){
   ArrayList<PointF> projected=new ArrayList<>();
   for(PointF q:line)projected.add(new PointF(w/2+panX+(q.x-(minX+maxX)/2)*scale,h/2+panY+(q.y-(minY+maxY)/2)*scale));
   branchScreen.add(projected);
   for(int i=1;i<projected.size();i++){PointF a=projected.get(i-1),b=projected.get(i);c.drawLine(a.x,a.y,b.x,b.y,p);}
  }
  if(!branchWarning.isEmpty()){p.setColor(0xffffcf73);p.setTextSize(8*density);c.drawText(branchWarning,w/2,h-2*density,p);}
  p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(1.7f*density);p.setColor(0xff607b79);
  for(int i=1;i<screen.size();i++){PointF a=screen.get(i-1),b=screen.get(i);c.drawLine(a.x,a.y,b.x,b.y,p);}
  if(selected>=0&&selected+1<screen.size()){PointF a=screen.get(selected),b=screen.get(selected+1);p.setStrokeWidth(3.2f*density);p.setColor(0xff28d5c7);c.drawLine(a.x,a.y,b.x,b.y,p);}
  for(int i=0;i<screen.size();i++){PointF q=screen.get(i);p.setColor(selected>=0&&(i==selected||i==selected+1)?0xff28d5c7:0xff819493);c.drawCircle(q.x,q.y,2.4f*density,p);}
  if(selected>=0&&selected+1<screen.size()){
   PointF a=screen.get(selected),b=screen.get(selected+1);
   float mx=(a.x+b.x)/2,my=(a.y+b.y)/2;
   if(mx>=0&&mx<=w&&my>=0&&my<=h){
    p.setTextSize(10*density);p.setColor(0xff28d5c7);
    c.drawText("A"+(selected+1),Math.max(12*density,Math.min(w-12*density,mx)),Math.max(10*density,my-6*density),p);
   }
  }
 }
 private float downX,downY;
 @Override public boolean onTouchEvent(MotionEvent e){
  int action=e.getActionMasked();
  if(action==MotionEvent.ACTION_DOWN){
   multiTouch=false;dragging=false;downX=lastX=e.getX();downY=lastY=e.getY();
   if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
  }
  if(action==MotionEvent.ACTION_POINTER_DOWN){multiTouch=true;MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);taps.onTouchEvent(cancel);cancel.recycle();}
  pinch.onTouchEvent(e);
  if(!multiTouch)taps.onTouchEvent(e);
  if(action==MotionEvent.ACTION_MOVE&&!multiTouch&&!pinch.isInProgress()){
   if(Math.hypot(e.getX()-downX,e.getY()-downY)>android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop())dragging=true;
   if(dragging&&zoom>1){panX+=e.getX()-lastX;panY+=e.getY()-lastY;clampPan();invalidate();}
   lastX=e.getX();lastY=e.getY();
  }
  if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
   if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
  }
  return true;
 }
 private void selectAt(float x,float y){
  if(multiTouch||dragging)return;
  int best=-1;double distance=18*density;
  for(int i=1;i<screen.size();i++){
   double d=segmentDistance(x,y,screen.get(i-1),screen.get(i));
   if(d<distance){distance=d;best=i-1;}
  }
  // An overview-only branch must not silently select a neighbouring main section.
  for(List<PointF> line:branchScreen)for(int i=1;i<line.size();i++){
   if(segmentDistance(x,y,line.get(i-1),line.get(i))+1*density<distance)return;
  }
  if(best>=0&&selection!=null){performClick();selection.accept(best);}
 }
 private static double segmentDistance(float x,float y,PointF a,PointF b){
  double dx=b.x-a.x,dy=b.y-a.y,n=dx*dx+dy*dy;
  if(n<=0)return Double.POSITIVE_INFINITY;
  double t=Math.max(0,Math.min(1,((x-a.x)*dx+(y-a.y)*dy)/n));
  return Math.hypot(x-a.x-t*dx,y-a.y-t*dy);
 }
 @Override public boolean performClick(){super.performClick();return true;}
}
