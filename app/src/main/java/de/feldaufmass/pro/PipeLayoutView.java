package de.feldaufmass.pro;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.MotionEvent;
import java.util.ArrayList;
import java.util.List;

public final class PipeLayoutView extends View {
    public interface Selection { void select(int index); }
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ProfileDimensionRenderer annotations=new ProfileDimensionRenderer(p);
    private List<PipeLayout.Pipe> pipes=new ArrayList<>();
    private double width=1,depth=1, minGap=0,minCover=0;
    public void setRequirements(double gap,double cover){
        PipeLayout.warnings(pipes,width,depth,gap,cover);
        minGap=gap;minCover=cover;invalidate();
    }
    private double cutLeft,cutRight,deck,base;
    private int surfaceColor=0xff777777;
    private boolean civilProfile;
    private SteppedTrenchGeometry steppedProfile;
    private String selectedSoleId;
    void selectSole(String id){selectedSoleId=id;invalidate();}
    void setSteppedProfile(SteppedTrenchGeometry geometry){
        steppedProfile=geometry;
        if(geometry!=null){width=geometry.bottomWidth();depth=geometry.maxDepth();slopeAngle=geometry.leftAngle;}
        invalidate();
    }
    SteppedTrenchGeometry steppedProfile(){return steppedProfile;}
    private double slopeAngle=TrenchGeometry.DEFAULT_ANGLE;
    public void setSlopeAngle(double angle){TrenchGeometry.sideRun(0,angle);slopeAngle=angle;invalidate();}
    public double slopeAngle(){return slopeAngle;}
    public double excavationArea(){return steppedProfile==null?TrenchGeometry.area(width,depth,slopeAngle):steppedProfile.area();}
    private boolean asphaltProfile;
    public void setAsphaltProfile(boolean asphalt){asphaltProfile=asphalt;invalidate();}
    public void setCivilProfile(double left,double right,double deck,double base,int color){
        civilProfile=true;cutLeft=Double.isFinite(left)?Math.max(0,left):0;cutRight=Double.isFinite(right)?Math.max(0,right):0;
        this.deck=Double.isFinite(deck)?Math.max(0,deck):0;this.base=Double.isFinite(base)?Math.max(0,base):0;surfaceColor=color;invalidate();
    }
    private float scale,cx,bottom;
    private float viewZoom=1f,viewPanX,viewPanY,lastGestureX,lastGestureY,lastSpan;
    private boolean viewportEnabled,viewportGesture,viewportPinch,resetPressed;
    void enableViewport(){viewportEnabled=true;invalidate();}
    void resetViewport(){viewZoom=1f;viewPanX=0;viewPanY=0;invalidate();}
    private void applyViewport(){
        float centerX=getWidth()/2f,centerY=getHeight()/2f;
        cx=centerX+(cx-centerX)*viewZoom+viewPanX;
        bottom=centerY+(bottom-centerY)*viewZoom+viewPanY;
        scale*=viewZoom;
    }
    private void constrainViewport(){
        viewPanX=Math.max(-getWidth()*viewZoom,Math.min(getWidth()*viewZoom,viewPanX));
        viewPanY=Math.max(-getHeight()*viewZoom,Math.min(getHeight()*viewZoom,viewPanY));
    }
    private boolean viewportChanged(){return viewZoom!=1f||Math.abs(viewPanX)>1||Math.abs(viewPanY)>1;}
    private boolean resetHit(float x,float y){
        float d=getResources().getDisplayMetrics().density;
        return viewportEnabled&&viewportChanged()&&x>=getWidth()-44*d&&y<=44*d;
    }
    private void drawViewportReset(Canvas c){
        if(!viewportEnabled||!viewportChanged())return;
        float d=getResources().getDisplayMetrics().density,x=getWidth()-22*d,y=22*d;
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xe6111c1d);c.drawRoundRect(x-19*d,y-19*d,x+19*d,y+19*d,6*d,6*d,paint);
        paint.setColor(0xff28d5c7);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.7f*d);
        c.drawArc(x-8*d,y-8*d,x+8*d,y+8*d,35,285,false,paint);
        c.drawLine(x-8*d,y-5*d,x-8*d,y+2*d,paint);c.drawLine(x-8*d,y-5*d,x-1*d,y-5*d,paint);
    }
    private void cancelObjectDrag(){
        removeCallbacks(openProfileHold);
        if(dragged>=0&&original!=null&&dragged<pipes.size())pipes.set(dragged,original);
        dragged=-1;original=null;moving=false;
    }
    private void pinchBaseline(MotionEvent e){
        lastGestureX=(e.getX(0)+e.getX(1))/2;lastGestureY=(e.getY(0)+e.getY(1))/2;
        lastSpan=(float)Math.hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1));
    }
    private boolean viewportTouch(MotionEvent e){
        if(!viewportEnabled)return false;
        int a=e.getActionMasked();
        if(a==MotionEvent.ACTION_DOWN){
            viewportGesture=false;viewportPinch=false;resetPressed=resetHit(e.getX(),e.getY());
            lastGestureX=e.getX();lastGestureY=e.getY();
            return resetPressed;
        }
        if(resetPressed){if(a==MotionEvent.ACTION_UP){resetPressed=false;resetViewport();}else if(a==MotionEvent.ACTION_CANCEL)resetPressed=false;return true;}
        if(holdOpened)return false;
        if(a==MotionEvent.ACTION_POINTER_DOWN&&e.getPointerCount()>=2){
            cancelObjectDrag();viewportGesture=true;viewportPinch=true;pinchBaseline(e);
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
            invalidate();return true;
        }
        if(viewportGesture){
            if(a==MotionEvent.ACTION_MOVE&&viewportPinch&&e.getPointerCount()>=2){
                float x=(e.getX(0)+e.getX(1))/2,y=(e.getY(0)+e.getY(1))/2;
                float span=(float)Math.hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1));
                if(lastSpan>1&&span>1){
                    float next=Math.max(1f,Math.min(8f,viewZoom*span/lastSpan)),ratio=next/viewZoom;
                    float cx=getWidth()/2f,cy=getHeight()/2f;
                    viewPanX=x-cx-(lastGestureX-cx-viewPanX)*ratio;
                    viewPanY=y-cy-(lastGestureY-cy-viewPanY)*ratio;viewZoom=next;
                }
                lastGestureX=x;lastGestureY=y;lastSpan=span;
                constrainViewport();invalidate();
            }else if(a==MotionEvent.ACTION_POINTER_UP){
                viewportPinch=false;int remaining=e.getActionIndex()==0?1:0;
                lastGestureX=e.getX(remaining);lastGestureY=e.getY(remaining);
            }else if(a==MotionEvent.ACTION_MOVE&&!viewportPinch&&e.getPointerCount()==1){
                viewPanX+=e.getX()-lastGestureX;viewPanY+=e.getY()-lastGestureY;
                lastGestureX=e.getX();lastGestureY=e.getY();constrainViewport();invalidate();
            }else if(a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){
                viewportGesture=false;viewportPinch=false;
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
            }
            return true;
        }
        if(a==MotionEvent.ACTION_MOVE&&dragged<0&&dimensionCandidate==null&&!dimensionMoving&&Math.hypot(e.getX()-startX,e.getY()-startY)>android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop()){
            cancelObjectDrag();viewportGesture=true;lastGestureX=e.getX();lastGestureY=e.getY();
            viewPanX+=e.getX()-startX;viewPanY+=e.getY()-startY;
            constrainViewport();invalidate();return true;
        }
        return false;
    }
    private Selection selection;
    public interface Move { void move(int index,double offset,double bedding); }
    private Move move;
    interface PendingPlacement { void place(PipeLayout.Pipe pipe,double offset,double bedding,boolean moved); }
    private PendingPlacement pendingPlacement;
    private List<PipeLayout.Pipe> pendingUtilities=new ArrayList<>();
    private java.util.Set<String> pendingUnknownDiameters=new java.util.HashSet<>();
    void setPendingUnknownDiameters(java.util.Set<String> ids){pendingUnknownDiameters=new java.util.HashSet<>(ids);invalidate();}
    private PipeLayout.Pipe pendingDrag;
    private double pendingOffset,pendingBedding;
    private float pendingStartX,pendingStartY,pendingScale;
    private boolean pendingMoved;
    void setPendingPlacement(PendingPlacement callback){pendingPlacement=callback;}
    void setPendingUtilities(List<PipeLayout.Pipe> utilities){
        pendingUtilities=new ArrayList<>(utilities);pendingDrag=null;invalidate();
    }
    private boolean pendingUtilityTouch(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            if(pendingPlacement==null||scale<=0)return false;
            double best=Double.POSITIVE_INFINITY;
            for(PipeLayout.Pipe pipe:pendingUtilities){
                double d=Math.hypot(event.getX()-cx-pipe.offset*scale,event.getY()-bottom+pipe.centerHeight()*scale);
                if(d<=Math.max(pipe.diameter*scale/2,18*getResources().getDisplayMetrics().density)&&d<best){best=d;pendingDrag=pipe;}
            }
            if(pendingDrag==null)return false;
            int confirmed=hit(event.getX(),event.getY());
            if(confirmed>=0){
                PipeLayout.Pipe p=pipes.get(confirmed);
                double distance=Math.hypot(event.getX()-cx-p.offset*scale,event.getY()-bottom+p.centerHeight()*scale);
                if(distance<best){pendingDrag=null;return false;}
            }
            pendingStartX=event.getX();pendingStartY=event.getY();pendingScale=scale;
            pendingOffset=pendingDrag.offset;pendingBedding=pendingDrag.bedding;pendingMoved=false;
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if(pendingDrag==null)return false;
        if(action==MotionEvent.ACTION_MOVE){
            float dx=event.getX()-pendingStartX,dy=event.getY()-pendingStartY;
            if(Math.hypot(dx,dy)>android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop())pendingMoved=true;
            if(pendingMoved){
                pendingOffset=Math.round((pendingDrag.offset+dx/pendingScale)*1000)/1000.0;
                pendingBedding=Math.max(0,Math.round((pendingDrag.bedding-dy/pendingScale)*1000)/1000.0);
                invalidate();
            }
            return true;
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN){
            PipeLayout.Pipe pipe=pendingDrag;pendingDrag=null;invalidate();
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
            if(action==MotionEvent.ACTION_UP&&pendingPlacement!=null)pendingPlacement.place(pipe,pendingOffset,pendingBedding,pendingMoved);
            return true;
        }
        return true;
    }
    private int dragged=-1, selectedPipe=-1;
    private boolean compactLabels;
    private Runnable legendSelectionChanged;
    void setCompactLabels(boolean value){compactLabels=value;annotations.setInteractive(value);invalidate();}
    void setLegendSelectionChanged(Runnable callback){legendSelectionChanged=callback;}
    int legendSelectedPipe(){return selectedPipe;}
    void toggleLegendPipe(int index){setSelectedPipe(selectedPipe==index?-1:index);}
    private String pipeDimensionKey(int index){
        PipeLayout.Pipe pipe=pipes.get(index);
        if(pipe.utilityId!=null&&!pipe.utilityId.isEmpty())return "utility:"+pipe.utilityId;
        // Legacy local pipes may lack a persistent utility ID; distinguish equal names by occurrence.
        int occurrence=0;
        for(int i=0;i<index;i++)if(pipes.get(i).name.equals(pipe.name)&&java.util.Objects.equals(pipes.get(i).soleId,pipe.soleId))occurrence++;
        return "local:"+String.valueOf(pipe.soleId)+":"+pipe.name+":"+occurrence;
    }
    String utilityNumber(int index){
        boolean cable=isCable(pipes.get(index));int count=0;
        for(int i=0;i<=index;i++)if(isCable(pipes.get(i))==cable)count++;
        return (cable?"K":"R")+count;
    }
    static boolean isCable(PipeLayout.Pipe pipe){
        String n=pipe.name.toLowerCase(java.util.Locale.ROOT);
        if(n.startsWith("kabelschutzrohr"))return false;
        // The catalogue key survives AR import even when the displayed name is
        // shortened, renamed or contains only the manufacturer's designation.
        if(pipe.catalogKey!=null){
            for(CableCatalog.Entry entry:CableCatalog.entries())
                if(pipe.catalogKey.equals(entry.key()))return true;
            for(PipeCatalog.Entry entry:PipeCatalog.entries())
                if(pipe.catalogKey.equals(entry.key()))return false;
        }
        return n.contains("kabel")||n.contains("glasfaser")||n.contains("telekommunikation")
            ||n.contains("nayy")||n.contains("nyy")||n.contains("na2xs2y")||n.contains("speedpipe")
            ||n.contains("mikrorohr")||n.contains("fasern")||n.contains("fernmelde");
    }
    public void setSelectedPipe(int index){selectedPipe=index;invalidate();if(legendSelectionChanged!=null)legendSelectionChanged.run();}
    private float startX,startY,dragScale,dragCx,dragBottom;
    private PipeLayout.Pipe original;
    private boolean moving;
    interface ProfileHold { void hold(int index,float x,float y,double offset,double axisHeight); }
    private ProfileHold profileHold;
    interface MaterialTap { void select(int sole,String material); }
    private MaterialTap materialTap;
    void setMaterialTap(MaterialTap callback){materialTap=callback;}
    private static final class MaterialHit { final android.graphics.RectF bounds; final int sole; final String material; MaterialHit(float l,float t,float r,float b,int sole,String material){bounds=new android.graphics.RectF(l,t,r,b);this.sole=sole;this.material=material;} }
    private final List<MaterialHit> materialHits=new ArrayList<>();
    private int drawingSole=0;
    private boolean tapMaterial(float x,float y){if(materialTap==null||touchTrench==null)return false;android.graphics.Region region=new android.graphics.Region();region.setPath(touchTrench,new android.graphics.Region(0,0,getWidth(),getHeight()));if(!region.contains((int)x,(int)y))return false;for(int i=materialHits.size()-1;i>=0;i--){MaterialHit h=materialHits.get(i);if(h.bounds.contains(x,y)){materialTap.select(h.sole,h.material);return true;}}return false;}
    private String dimensionCandidate;
    private boolean dimensionMoving;
    private float dimensionStartX,dimensionStartY;
    private String dimensionSection="";
    void setDimensionSection(String key){
        if(key.equals(dimensionSection))return;
        dimensionSection=key;
        annotations.restorePositions(getContext().getSharedPreferences("profile_dimension_positions",Context.MODE_PRIVATE).getString(key,"{}"));invalidate();
    }
    private final Runnable openDimensionHold=()->{
        if(dimensionCandidate==null)return;
        dimensionMoving=true;annotations.startDrag(dimensionCandidate);
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);invalidate();
    };
    private boolean handleDimensionTouch(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            dimensionCandidate=annotations.hit(event.getX(),event.getY());dimensionMoving=false;
            if(dimensionCandidate==null)return false;
            dimensionStartX=event.getX();dimensionStartY=event.getY();
            removeCallbacks(openProfileHold);postDelayed(openDimensionHold,RadialMenu.HOLD_MS);
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if(dimensionCandidate==null)return false;
        float dx=event.getX()-dimensionStartX,dy=event.getY()-dimensionStartY;
        if(action==MotionEvent.ACTION_MOVE){
            if(dimensionMoving){annotations.drag(dx,dy);invalidate();}
            else if(Math.hypot(dx,dy)>18*getResources().getDisplayMetrics().density)removeCallbacks(openDimensionHold);
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN){
            removeCallbacks(openDimensionHold);
            if(dimensionMoving){
                annotations.finishDrag(action!=MotionEvent.ACTION_UP);
                if(action==MotionEvent.ACTION_UP&&!dimensionSection.isEmpty())getContext().getSharedPreferences("profile_dimension_positions",Context.MODE_PRIVATE).edit().putString(dimensionSection,annotations.positions()).apply();
            }
            if(!dimensionMoving&&action==MotionEvent.ACTION_UP&&Math.hypot(dx,dy)<=android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop())editPipeDimension(dimensionCandidate);
            dimensionCandidate=null;dimensionMoving=false;invalidate();
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
        }
        return true;
    }
    private void editPipeDimension(String key){
        if(move==null||key==null)return;
        int index=-1;String kind="";
        for(int i=0;i<pipes.size();i++)for(String suffix:new String[]{"left","right","cover"}){
            if(key.equals(pipeDimensionKey(i)+":"+suffix)&&(index<0||i==selectedPipe)){index=i;kind=suffix;}
        }
        int other=-1;
        if(index<0&&selectedPipe>=0&&selectedPipe<pipes.size()){
            for(int j=0;j<pipes.size();j++)if(j!=selectedPipe&&key.equals("gap:"+pipeDimensionKey(Math.min(selectedPipe,j))+":"+pipeDimensionKey(Math.max(selectedPipe,j)))){index=selectedPipe;other=j;kind="gap";break;}
        }
        if(index<0)return;
        final PipeLayout.Pipe reference=other<0?null:pipes.get(other);
        final int target=index;final String axis=kind;final PipeLayout.Pipe old=pipes.get(index);
        final String section=dimensionSection;
        if(old.fixed){android.widget.Toast.makeText(getContext(),"Position zuerst entsperren.",android.widget.Toast.LENGTH_SHORT).show();return;}
        double current=reference!=null?Math.hypot(old.offset-reference.offset,old.centerHeight()-reference.centerHeight())-(old.diameter+reference.diameter)/2:axis.equals("left")?width/2+old.offset-old.diameter/2:axis.equals("right")?width/2-old.offset-old.diameter/2:depth-old.bedding-old.diameter;
        android.widget.EditText field=new android.widget.EditText(getContext());
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        field.setText(String.format(java.util.Locale.GERMANY,"%.3f",current));field.setSelectAllOnFocus(true);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(getContext()).setTitle(old.name+" · "+(axis.equals("left")?"Abstand links":axis.equals("right")?"Abstand rechts":axis.equals("gap")?"Leitungsabstand":"Überdeckung")+" (m)").setView(field).setNegativeButton("Abbrechen",null).setPositiveButton("Übernehmen",null).create();
        dialog.setOnShowListener(d->{field.requestFocus();field.selectAll();dialog.getButton(-1).setOnClickListener(v->{
            try{
                double value=Double.parseDouble(field.getText().toString().trim().replace(',','.'));
                if(!Double.isFinite(value)||value<0||!section.equals(dimensionSection)||target>=pipes.size()||pipes.get(target)!=old)throw new IllegalArgumentException();
                double x=old.offset,bed=old.bedding;
                if(axis.equals("left"))x=value-width/2+old.diameter/2;
                else if(axis.equals("right"))x=width/2-old.diameter/2-value;
                else if(reference!=null){
                    double dx=old.offset-reference.offset,dy=old.centerHeight()-reference.centerHeight(),distance=Math.hypot(dx,dy);
                    if(distance<1e-8||!pipes.contains(reference))throw new IllegalArgumentException();
                    double next=value+(old.diameter+reference.diameter)/2;
                    x=reference.offset+dx/distance*next;
                    bed=reference.centerHeight()+dy/distance*next-old.diameter/2;
                }else bed=depth-old.diameter-value;
                if(bed<0||!containsProfileCircle(x,bed+old.diameter/2,old.diameter/2))throw new IllegalArgumentException();
                move.move(target,x,bed);dialog.dismiss();
            }catch(RuntimeException ex){field.setError("Maß außerhalb des Profils oder Profil geändert");}
        });});
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
    }
    private boolean holdOpened;
    private android.graphics.Path touchTrench;
    void setProfileHold(ProfileHold callback){profileHold=callback;}
    void selectProfilePipe(int index){
        if(index>=0&&index<pipes.size()&&selection!=null)selection.select(index);
    }
    boolean containsProfileCircle(double offset,double axisHeight,double radius){
        if(touchTrench==null||!Float.isFinite(scale)||scale<=0||!Double.isFinite(offset)||!Double.isFinite(axisHeight)||!Double.isFinite(radius)||radius<=0)return false;
        android.graphics.Path circle=new android.graphics.Path();
        circle.addCircle(cx+(float)(offset*scale),bottom-(float)(axisHeight*scale),(float)(radius*scale),android.graphics.Path.Direction.CW);
        android.graphics.Path outside=new android.graphics.Path(circle);
        return outside.op(touchTrench,android.graphics.Path.Op.DIFFERENCE)&&outside.isEmpty();
    }
    private final Runnable openProfileHold=()->{
        if(profileHold==null||moving||dragScale<=0)return;
        int target=dragged;
        if(target<0){
            if(touchTrench==null)return;
            android.graphics.Region region=new android.graphics.Region();
            region.setPath(touchTrench,new android.graphics.Region(0,0,getWidth(),getHeight()));
            if(!region.contains((int)startX,(int)startY))target=-2;
        }
        profileHold.hold(target,startX,startY,(startX-dragCx)/dragScale,(dragBottom-startY)/dragScale);
        holdOpened=RadialMenu.isOpen();
    };
    @Override protected void onDetachedFromWindow(){removeCallbacks(openProfileHold);removeCallbacks(openDimensionHold);annotations.finishDrag(true);dimensionCandidate=null;dimensionMoving=false;super.onDetachedFromWindow();}
    public void setMove(Move move){this.move=move;}
    public PipeLayoutView(Context context){super(context);setBackgroundColor(android.graphics.Color.BLACK);setContentDescription("Rohrquerschnitt");}
    private List<FillLayerOrder.Layer> fillLayers=new ArrayList<>();
    private final java.util.Map<String,List<FillLayerOrder.Layer>> soleFillLayers=new java.util.LinkedHashMap<>();
    void setSoleFillLayers(java.util.Map<String,List<FillLayerOrder.Layer>> layers){
        soleFillLayers.clear();
        for(java.util.Map.Entry<String,List<FillLayerOrder.Layer>> entry:layers.entrySet())
            soleFillLayers.put(entry.getKey(),new ArrayList<>(entry.getValue()));
        invalidate();
    }
    void setFillLayers(List<FillLayerOrder.Layer> layers){
        fillLayers=new ArrayList<>(layers);invalidate();
    }
    private ProfileMaterialRenderer.Pattern fillPattern(String material){
        return ProfileMaterialRenderer.patternForMaterial(material);
    }
    private void drawFillDimensions(Canvas c,String soleKey,float edge,float localBottom,float density,List<FillLayerOrder.Layer> layers,double localDepth){
        List<FillLayerOrder.Layer> resolved;
        try{resolved=FillLayerOrder.resolve(layers,localDepth);}catch(IllegalArgumentException ex){return;}
        float column=Math.min(getWidth()-65*density,edge+18*density);
        if(column<edge+4*density)return;
        double cursor=0;
        for(FillLayerOrder.Layer layer:resolved){
            float lower=localBottom-(float)(cursor*scale);cursor+=layer.thickness;
            float upper=localBottom-(float)(cursor*scale);
            if(layer.thickness<=1e-8)continue;
            p.setStyle(Paint.Style.FILL);p.setColor(0xffcbd6d5);p.setStrokeWidth(Math.max(.6f,.55f*density));
            c.drawLine(edge,upper,column+4*density,upper,p);
            c.drawLine(edge,lower,column+4*density,lower,p);
            annotations.dimension(c,"fill:"+soleKey+":"+layer.id,column,upper,column,lower,layer.thickness);
        }
    }
    private void drawFillLayers(Canvas c,float left,float right,float bottom,float density){
        drawLayerStack(c,left,right,bottom,density,fillLayers,depth);
    }
    private void drawLayerStack(Canvas c,float left,float right,float bottom,float density,List<FillLayerOrder.Layer> layers,double localDepth){
        double cursor=0;
        List<FillLayerOrder.Layer> resolved;
        try{resolved=FillLayerOrder.resolve(layers,localDepth);}catch(IllegalArgumentException ex){return;}
        for(FillLayerOrder.Layer layer:resolved){
            float yBottom=bottom-(float)(cursor*scale);cursor+=layer.thickness;
            float yTop=bottom-(float)(cursor*scale);
            if(yBottom<=yTop)continue;
            texture(c,left,yTop,right,yBottom,fillPattern(layer.material));
            materialHits.add(new MaterialHit(left,yTop,right,yBottom,drawingSole,layer.material));
            p.setStyle(Paint.Style.STROKE);p.setColor(0xff607573);p.setStrokeWidth(Math.max(.6f,density*.5f));c.drawLine(left,yTop,right,yTop,p);
            p.setStyle(Paint.Style.FILL);
        }
    }
    public void setLayoutData(List<PipeLayout.Pipe> pipes,double width,double depth){
        if(!Double.isFinite(width)||width<=0||!Double.isFinite(depth)||depth<=0)throw new IllegalArgumentException("Ungültige Grabenmaße");
        if(selectedPipe>=0&&(selectedPipe>=pipes.size()||selectedPipe>=this.pipes.size()||!java.util.Objects.equals(this.pipes.get(selectedPipe).utilityId,pipes.get(selectedPipe).utilityId)||!this.pipes.get(selectedPipe).name.equals(pipes.get(selectedPipe).name)))selectedPipe=-1;
        this.pipes=new ArrayList<>(pipes);pendingUtilities.clear();pendingUnknownDiameters.clear();pendingDrag=null;this.width=width;this.depth=depth;steppedProfile=null;fillLayers.clear();soleFillLayers.clear();invalidate();
    }
    /** Material names reflect the layers of this cross-section, not project defaults. */
    private String legendSurface="";
    String materialLegend(String surface){legendSurface=surface;return materialLegend(surface,true);}
    String materialOnlyLegend(){return materialLegend(legendSurface,false);}
    String materialLegend(String surface,boolean includePipes){
        java.util.LinkedHashSet<String> rows=new java.util.LinkedHashSet<>();
        boolean stepped=steppedProfile!=null&&steppedProfile.soles.size()>1;
        double top=civilProfile||stepped?Math.min(depth,deck):0;
        double support=civilProfile||stepped?Math.min(Math.max(0,depth-top),base):0;
        if(top>0&&!(stepped&&hasConfiguredSoleFill()))rows.add(asphaltProfile?"Asphalt":surface==null||surface.trim().isEmpty()||"Unbekannt".equals(surface)?"Deckschicht":surface);
        if(support>0&&!(stepped&&hasConfiguredSoleFill()))rows.add("Tragschicht");
        boolean bed=false,fill=false;
        if(stepped){
            for(SteppedTrenchGeometry.Sole sole:steppedProfile.soles){
                if(sole.bedding>0)bed=true;
                if(sole.depth-top-support-sole.bedding>1e-8)fill=true;
            }
        }else{
            double bedding=0;
            if(civilProfile&&!pipes.isEmpty()){
                double smallest=Double.POSITIVE_INFINITY;
                for(PipeLayout.Pipe pipe:pipes)smallest=Math.min(smallest,pipe.bedding);
                if(Double.isFinite(smallest))bedding=Math.max(0,Math.min(smallest,depth-top-support));
            }
            bed=bedding>0;fill=depth-top-support-bedding>1e-8;
        }
        if(stepped&&hasConfiguredSoleFill()){
            for(SteppedTrenchGeometry.Sole sole:steppedProfile.soles){
                List<FillLayerOrder.Layer> layers=soleFillLayers.get(sole.id);
                if(layers==null||layers.isEmpty()){rows.add("Nicht zugeordnet");}
                else try{double assigned=0;for(FillLayerOrder.Layer layer:FillLayerOrder.resolve(layers,sole.depth)){if(layer.thickness>0)rows.add(layer.material);assigned+=layer.thickness;}if(assigned<sole.depth-1e-8)rows.add("Nicht zugeordnet");}catch(IllegalArgumentException ex){rows.add("Schichtaufbau prüfen");}
            }
        }
        else if(fillLayers.isEmpty()){if(fill)rows.add("Verfüllung");if(bed)rows.add("Bettung");}
        else try{for(FillLayerOrder.Layer layer:FillLayerOrder.resolve(fillLayers,depth))if(layer.thickness>0)rows.add(layer.material);}catch(IllegalArgumentException ex){rows.add("Schichtaufbau prüfen");}
        if(!stepped&&civilProfile&&asphaltProfile&&top>0){
            rows.add("Asphaltschnitt");
            if(cutLeft>0||cutRight>0)rows.add("Rückschnitt");
        }
        if(includePipes)for(PipeLayout.Pipe pipe:pipes)if(pipe.diameter>0)rows.add(pipe.name);
        return rows.isEmpty()?"":"Legende: "+android.text.TextUtils.join(" · ",rows);
    }
    double profileWidth(){return width;}
    double profileDepth(){return depth;}
    double profileDeck(){return deck;}
    double profileBase(){return base;}
    List<PipeLayout.Pipe> profilePipes(){return new ArrayList<>(pipes);}
    public String dimensionSummary(){return String.format(java.util.Locale.GERMANY,"Breite: %.2f m\nTiefe: %.2f m",width,depth);}
    public void setSelection(Selection selection){this.selection=selection;}
    private void texture(Canvas c,float l,float t,float r,float b,ProfileMaterialRenderer.Pattern pattern){
        ProfileMaterialRenderer.draw(c,p,getWidth(),getHeight(),getResources().getDisplayMetrics().density,l,t,r,b,pattern);
    }
    private final java.util.Map<String,UtilityProtection> utilityProtectionById=new java.util.HashMap<>();
    void setUtilityProtection(java.util.List<StationedUtility> utilities){
        utilityProtectionById.clear();
        for(StationedUtility u:utilities)utilityProtectionById.put(u.id,u.protection);
        invalidate();
    }
    private void drawUtilityProtection(Canvas c,PipeLayout.Pipe pipe,float x,float crown,float density,android.graphics.Path trench){
        UtilityProtection protection=utilityProtectionById.get(pipe.utilityId);
        if(protection==null)return;
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        boolean conflict=false,raised=false;
        float highestPlate=Float.POSITIVE_INFINITY;
        c.save();c.clipPath(trench);
        for(int type=1;type>=0;type--){
            int count=type==0?protection.bands:protection.plateRows;
            double width=type==0?protection.bandWidth:protection.plateWidth;
            double clearance=type==0?protection.bandClearance:protection.plateClearance;
            double offset=type==0?protection.bandOffset:protection.plateOffset;
            float nominalY=crown-(float)(clearance*scale);
            for(int i=0;i<count;i++){
                float center=x+(float)((offset+(i-(count-1)/2.0)*width)*scale);
                float half=(float)(width*scale/2);
                float height=type==0?Math.max(1,density):(float)(protection.plateThickness*scale);
                float y=nominalY;
                if(type==0&&Float.isFinite(highestPlate))y=Math.min(y,highestPlate-(float)(.01*scale));
                double underside=(bottom-y)/scale;
                double resolved=ProtectionElevation.raise((center-cx)/scale,width,underside,type==0?0:protection.plateThickness,clearance,pipes,pipe);
                y=bottom-(float)(resolved*scale);
                raised|=y<nominalY-.01f;
                if(type==1)highestPlate=Math.min(highestPlate,y-height);
                android.graphics.Path footprint=new android.graphics.Path();
                footprint.addRect(center-half,y-height,center+half,y,android.graphics.Path.Direction.CW);
                android.graphics.Path outside=new android.graphics.Path(footprint);
                outside.op(trench,android.graphics.Path.Op.DIFFERENCE);
                boolean invalid=!outside.isEmpty();
                for(PipeLayout.Pipe other:pipes){
                    if(other==pipe)continue;
                    float ox=cx+(float)(other.offset*scale),oy=bottom-(float)(other.centerHeight()*scale),radius=(float)(other.diameter*scale/2);
                    float nearestX=Math.max(center-half,Math.min(center+half,ox)),nearestY=Math.max(y-height,Math.min(y,oy));
                    if(Math.hypot(ox-nearestX,oy-nearestY)<radius)invalid=true;
                }
                conflict|=invalid;
                if(type==0){
                    paint.setColor(invalid?0xffff5252:0xffeab83c);paint.setStrokeWidth(Math.max(1,density));paint.setPathEffect(new android.graphics.DashPathEffect(new float[]{4*density,2*density},0));
                    c.drawLine(center-half,y,center+half,y,paint);
                }else{
                    paint.setPathEffect(null);paint.setStyle(Paint.Style.FILL);paint.setColor(invalid?0xffff5252:0xffbc6555);
                    c.drawRect(center-half,y-height,center+half,y,paint);
                    paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(Math.max(.7f,density*.5f));paint.setColor(0xffe9b9ae);
                    c.drawRect(center-half,y-height,center+half,y,paint);
                }
            }
        }
        c.restore();
        if(conflict)annotations.drawLabel(c,"Leitungsschutz: Konflikt",x,crown-4*density,0xffff5252);
        else if(raised)annotations.drawLabel(c,"Leitungsschutz angehoben",x,crown-4*density,0xffeab83c);
    }
    private static final class UtilityGhost {
        final double x,y,d;
        final PipeLayout.Pipe source;
        UtilityGhost(double x,double y,double d,PipeLayout.Pipe source){this.x=x;this.y=y;this.d=d;this.source=source;}
    }
    private final List<UtilityGhost> utilityGhosts=new ArrayList<>();
    void setUtilityPreview(double offset,double height,double diameter){
        utilityGhosts.clear();
        if(Double.isFinite(offset)&&Double.isFinite(height)&&Double.isFinite(diameter)&&diameter>0)
            utilityGhosts.add(new UtilityGhost(offset,height,diameter,null));
        invalidate();
    }
    void setUtilityMovePreview(PipeLayout.Pipe selected,double offset,double height){
        utilityGhosts.clear();
        if(selected==null||!Double.isFinite(offset)||!Double.isFinite(height)){invalidate();return;}
        double dx=offset-selected.offset,dy=height-selected.centerHeight();
        boolean group=selected.utilityId!=null&&(selected.utilityId.startsWith("kabelsystem:")||selected.utilityId.startsWith("schutzrohr:"));
        for(PipeLayout.Pipe p:pipes){
            if(p==selected||(group&&selected.utilityId.equals(p.utilityId)))
                utilityGhosts.add(new UtilityGhost(p.offset+dx,p.centerHeight()+dy,p.diameter,p));
        }
        invalidate();
    }
    void setUtilityGroupPreview(double offset,double height,double diameter,double[][] positions){
        utilityGhosts.clear();
        if(Double.isFinite(offset)&&Double.isFinite(height)&&Double.isFinite(diameter)&&diameter>0)
            for(double[] p:positions)utilityGhosts.add(new UtilityGhost(offset+p[0],height+p[1],diameter,null));
        invalidate();
    }
    void clearUtilityPreview(){utilityGhosts.clear();invalidate();}
    private void drawUtilityPreview(Canvas c,float density){
        if(utilityGhosts.isEmpty()||!Float.isFinite(scale)||scale<=0)return;
        boolean valid=true;
        for(UtilityGhost g:utilityGhosts){
            if(!containsProfileCircle(g.x,g.y,g.d/2))valid=false;
            for(PipeLayout.Pipe pipe:pipes){
                boolean replaced=false;
                for(UtilityGhost moving:utilityGhosts)if(moving.source==pipe){replaced=true;break;}
                if(!replaced&&Math.hypot(pipe.offset-g.x,pipe.centerHeight()-g.y)<(pipe.diameter+g.d)/2-1e-9)valid=false;
            }
        }
        for(int i=0;i<utilityGhosts.size();i++)for(int j=0;j<i;j++){
            UtilityGhost a=utilityGhosts.get(i),b=utilityGhosts.get(j);
            if(a.source!=null&&b.source!=null&&PipeLayout.conduitPair(a.source,b.source)){
                if(PipeLayout.pairClearance(a.source,b.source)<-1e-9)valid=false;
            }else if(Math.hypot(a.x-b.x,a.y-b.y)<(a.d+b.d)/2-1e-9)valid=false;
        }
        Paint ghost=new Paint(Paint.ANTI_ALIAS_FLAG);
        for(UtilityGhost g:utilityGhosts){
            float x=cx+(float)(g.x*scale),y=bottom-(float)(g.y*scale),r=(float)(g.d*scale/2);
            if(!Float.isFinite(x)||!Float.isFinite(y)||!Float.isFinite(r))continue;
            ghost.setStyle(Paint.Style.FILL);ghost.setPathEffect(null);ghost.setColor(valid?0x4428d5c7:0x44ff6666);
            c.drawCircle(x,y,r,ghost);ghost.setColor(valid?0xff28d5c7:0xffff6666);ghost.setStyle(Paint.Style.STROKE);ghost.setStrokeWidth(2*density);
            ghost.setPathEffect(new android.graphics.DashPathEffect(new float[]{5*density,3*density},0));c.drawCircle(x,y,r,ghost);
        }
        UtilityGhost g=utilityGhosts.get(0);
        ghost.setPathEffect(null);ghost.setStyle(Paint.Style.FILL);ghost.setTextSize(11*density);
        c.drawText(valid?"Vorschau":"Position prüfen",cx+(float)((g.x+g.d/2)*scale)+4*density,bottom-(float)(g.y*scale),ghost);
    }
    private SteppedTrenchGeometry solePreview;
    private List<PipeLayout.Pipe> solePreviewPipes;
    void setSolePreview(SteppedTrenchGeometry geometry,List<PipeLayout.Pipe> proposed){
        solePreview=geometry;solePreviewPipes=new ArrayList<>(proposed);invalidate();
    }
    void clearSolePreview(){solePreview=null;solePreviewPipes=null;invalidate();}
    @Override protected void onDraw(Canvas c){
        if(solePreview==null){drawProfile(c);drawViewportReset(c);return;}
        SteppedTrenchGeometry savedGeometry=steppedProfile;
        List<PipeLayout.Pipe> savedPipes=pipes;
        double savedWidth=width,savedDepth=depth;
        float savedScale=scale,savedCx=cx,savedBottom=bottom;
        android.graphics.Path savedTrench=touchTrench;
        try{
            steppedProfile=solePreview;pipes=solePreviewPipes;
            width=solePreview.bottomWidth();depth=solePreview.maxDepth();
            drawProfile(c);
            Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);label.setColor(0xff28d5c7);
            label.setTextSize(12*getResources().getDisplayMetrics().density);
            c.drawText("Vorschau · nicht gespeichert",8*getResources().getDisplayMetrics().density,getHeight()-8*getResources().getDisplayMetrics().density,label);
        }finally{
            steppedProfile=savedGeometry;pipes=savedPipes;width=savedWidth;depth=savedDepth;
            scale=savedScale;cx=savedCx;bottom=savedBottom;touchTrench=savedTrench;
        }
    }
    private void drawProfile(Canvas c){
        materialHits.clear();drawingSole=0;
        super.onDraw(c);
        annotations.begin(getWidth(),getHeight(),getResources().getDisplayMetrics().density);
        float density=getResources().getDisplayMetrics().density;
        float pad=Math.min(32*density,Math.min(getWidth(),getHeight())*.14f);
        boolean technicalSheet=civilProfile&&getWidth()/density>=280&&getHeight()/density>=200;
        if(getWidth()<=0||getHeight()<=0)return;
        if(steppedProfile!=null&&steppedProfile.soles.size()>1){drawSteppedProfile(c,density,pad,technicalSheet);drawUtilityPreview(c,density);return;}
        double leftAngle=steppedProfile==null?slopeAngle:steppedProfile.leftAngle;
        double rightAngle=steppedProfile==null?slopeAngle:steppedProfile.rightAngle;
        double leftRun=civilProfile?TrenchGeometry.sideRun(depth,leftAngle):0;
        double rightRun=civilProfile?TrenchGeometry.sideRun(depth,rightAngle):0;
        double leftExtent=width/2+leftRun+cutLeft,rightExtent=width/2+rightRun+cutRight,above=depth;
        for(PipeLayout.Pipe pipe:pipes){leftExtent=Math.max(leftExtent,-pipe.offset+pipe.diameter/2);rightExtent=Math.max(rightExtent,pipe.offset+pipe.diameter/2);above=Math.max(above,pipe.bedding+pipe.diameter);}
        float annotationGutter=(technicalSheet||compactLabels&&!fillLayers.isEmpty())?Math.min(104*density,getWidth()*.30f):pad;
        scale=(float)Math.min((getWidth()-pad-annotationGutter)/(leftExtent+rightExtent),(getHeight()-2*pad)/above);
        if(technicalSheet)scale=Math.min(scale,(float)(getHeight()*.72/above));
        if(dragged>=0&&dragScale>0){scale=dragScale;cx=dragCx;bottom=dragBottom;}
        else{cx=(pad+getWidth()-annotationGutter)/2f+(float)((leftExtent-rightExtent)*scale/2);bottom=technicalSheet?(getHeight()+(float)(above*scale))/2f:getHeight()-pad;if(viewportEnabled)applyViewport();}
        if(!Float.isFinite(scale)||scale<=0)return;
        float left=cx-(float)(width*scale/2),right=cx+(float)(width*scale/2),top=bottom-(float)(depth*scale);
        float topLeft=left-(float)(leftRun*scale),topRight=right+(float)(rightRun*scale);
        android.graphics.Path trench=new android.graphics.Path();
        trench.moveTo(topLeft,top);trench.lineTo(topRight,top);trench.lineTo(right,bottom);trench.lineTo(left,bottom);trench.close();
        touchTrench=new android.graphics.Path(trench);
        // Clip the fill and all layers to the same trapezoid.
        c.save();c.clipPath(trench);
        if(fillLayers.isEmpty())texture(c,topLeft,top,topRight,bottom,ProfileMaterialRenderer.Pattern.BACKFILL);
        else {p.setStyle(Paint.Style.FILL);p.setColor(0xff000000);c.drawRect(topLeft,top,topRight,bottom,p);}
        if(civilProfile){float dt=top+(float)(Math.min(depth,deck)*scale),bt=top+(float)(Math.min(depth,deck+base)*scale);texture(c,topLeft,top,topRight,dt,asphaltProfile?ProfileMaterialRenderer.Pattern.ASPHALT:ProfileMaterialRenderer.Pattern.GRAVEL);texture(c,topLeft,dt,topRight,bt,ProfileMaterialRenderer.Pattern.GRAVEL);p.setColor(0xffeeeeee);if(deck>0)c.drawLine(left,dt,right,dt,p);if(base>0)c.drawLine(left,bt,right,bt,p);}
        // Bedding is the stored distance from trench bottom to pipe underside.
        // Do not assume a material thickness or cover that is not in the project.
        float beddingTop=bottom;
        if(civilProfile&&!pipes.isEmpty()){
            double bedding=Double.POSITIVE_INFINITY;
            for(PipeLayout.Pipe pipe:pipes)bedding=Math.min(bedding,pipe.bedding);
            if(Double.isFinite(bedding)&&bedding>0){
                float bedTop=bottom-(float)(Math.min(bedding,Math.max(0,depth-deck-base))*scale);
                beddingTop=bedTop;
                texture(c,topLeft,bedTop,topRight,bottom,ProfileMaterialRenderer.Pattern.SAND);
                p.setColor(0xffeeeeee);p.setStrokeWidth(Math.max(1f,density*.7f));
                c.drawLine(left,bedTop,right,bedTop,p);
            }
        }
        if(fillLayers.isEmpty()){materialHits.add(new MaterialHit(topLeft,top,topRight,bottom,0,"Verfüllboden"));if(beddingTop<bottom)materialHits.add(new MaterialHit(topLeft,beddingTop,topRight,bottom,0,"Sandbettung"));}
        if(!fillLayers.isEmpty())drawFillLayers(c,topLeft,topRight,bottom,density);
        c.restore();
        p.setColor(0xffeeeeee);p.setStrokeWidth(1.5f);c.drawLine(topLeft,top,topRight,top,p);
        p.setColor(0xff28d5c7);p.setStrokeWidth(Math.max(1f,1.35f*density));c.drawLine(topLeft,top,left,bottom,p);c.drawLine(topRight,top,right,bottom,p);c.drawLine(left,bottom,right,bottom,p);
        if(civilProfile){
            float a=topLeft-(float)(cutLeft*scale),b=topRight+(float)(cutRight*scale);
            // Extend surrounding ground across the engineering sheet, without changing excavation geometry.
            // Include the actual saw-cut offsets even when they exceed the display shoulder.
            float shoulder=technicalSheet?Math.min(28*density,Math.max(12*density,(right-left)*.35f)):16*density;
            float soilLeft=technicalSheet?Math.min(a,6*density):Math.max(0,Math.min(a,left-shoulder));
            float soilRight=technicalSheet?Math.max(b,getWidth()-6*density):Math.min(getWidth(),Math.max(b,right+shoulder));
            soilLeft=Math.max(0,soilLeft);soilRight=Math.min(getWidth(),soilRight);
            float deckBottom=top+(float)(Math.min(depth,deck)*scale),baseBottom=top+(float)(Math.min(depth,deck+base)*scale);
            android.graphics.Path leftGround=new android.graphics.Path();
            leftGround.moveTo(soilLeft,top);leftGround.lineTo(topLeft,top);leftGround.lineTo(left,bottom);leftGround.lineTo(soilLeft,bottom);leftGround.close();
            android.graphics.Path rightGround=new android.graphics.Path();
            rightGround.moveTo(topRight,top);rightGround.lineTo(soilRight,top);rightGround.lineTo(soilRight,bottom);rightGround.lineTo(right,bottom);rightGround.close();
            c.save();c.clipPath(leftGround);
            if(technicalSheet)ProfileMaterialRenderer.drawGroundContext(c,p,getWidth(),getHeight(),density,soilLeft,top,left,bottom);
            else texture(c,soilLeft,top,left,bottom,ProfileMaterialRenderer.Pattern.NATIVE_SOIL);
            texture(c,soilLeft,top,left,deckBottom,asphaltProfile?ProfileMaterialRenderer.Pattern.ASPHALT:ProfileMaterialRenderer.Pattern.GRAVEL);
            texture(c,soilLeft,deckBottom,left,baseBottom,ProfileMaterialRenderer.Pattern.GRAVEL);c.restore();
            c.save();c.clipPath(rightGround);
            if(technicalSheet)ProfileMaterialRenderer.drawGroundContext(c,p,getWidth(),getHeight(),density,right,top,soilRight,bottom);
            else texture(c,right,top,soilRight,bottom,ProfileMaterialRenderer.Pattern.NATIVE_SOIL);
            texture(c,right,top,soilRight,deckBottom,asphaltProfile?ProfileMaterialRenderer.Pattern.ASPHALT:ProfileMaterialRenderer.Pattern.GRAVEL);
            texture(c,right,deckBottom,soilRight,baseBottom,ProfileMaterialRenderer.Pattern.GRAVEL);c.restore();
            ProfileMaterialRenderer.drawExcavationEdge(c,p,trench,density,top,bottom,getWidth(),getHeight());
            p.setColor(0xff28d5c7);p.setStrokeWidth(Math.max(1f,1.35f*density));c.drawLine(topLeft,top,left,bottom,p);c.drawLine(topRight,top,right,bottom,p);c.drawLine(left,bottom,right,bottom,p);
            p.setTextSize(11*getResources().getDisplayMetrics().scaledDensity);

            p.setColor(0xffeeeeee);p.setStrokeWidth(Math.max(.7f,density*.7f));
            c.drawLine(soilLeft,top,soilRight,top,p);
            if(deckBottom>top)c.drawLine(soilLeft,deckBottom,soilRight,deckBottom,p);
            if(baseBottom>deckBottom)c.drawLine(soilLeft,baseBottom,soilRight,baseBottom,p);
            if(cutLeft+cutRight>0)annotations.dimension(c,"surface:cut-width",a,top-pad*.80f,b,top-pad*.80f,width+leftRun+rightRun+cutLeft+cutRight);
            // Show actual layer values, not illustrative sample dimensions.
            if((!compactLabels||fillLayers.isEmpty())&&deck>0&&deckBottom>top&&(technicalSheet||deckBottom-top>=10*density))annotations.leader(c,String.format(java.util.Locale.GERMANY,"%s %.2f m",asphaltProfile?"Asphalt":"Deckschicht",Math.min(depth,deck)),right-3*density,(top+deckBottom)/2,right+12*density,top+12*density,0xffeeeeee);
            if((!compactLabels||fillLayers.isEmpty())&&base>0&&baseBottom>deckBottom&&(technicalSheet||baseBottom-deckBottom>=10*density))annotations.leader(c,String.format(java.util.Locale.GERMANY,"Tragschicht %.2f m",Math.min(base,Math.max(0,depth-deck))),right-3*density,(deckBottom+baseBottom)/2,right+12*density,Math.max(deckBottom+12*density,top+32*density),0xffeeeeee);
            if(asphaltProfile&&deck>0){
                float cutBottom=deckBottom;
                p.setColor(0xffd5d9dc);p.setStrokeWidth(1.5f);
                c.drawLine(left,top-4,left,cutBottom,p);c.drawLine(right,top-4,right,cutBottom,p);
                android.graphics.PathEffect prior=p.getPathEffect();
                p.setPathEffect(new android.graphics.DashPathEffect(new float[]{4,2},0));
                p.setColor(0xffffb267);
                if(cutLeft>0)c.drawLine(a,top-4,a,cutBottom,p);
                if(cutRight>0)c.drawLine(b,top-4,b,cutBottom,p);
                p.setPathEffect(prior);
            }
        }
        p.setTextSize(11*getResources().getDisplayMetrics().scaledDensity);
        float widthY=top-pad*.28f,depthX=topLeft-pad*.55f;
        if(technicalSheet){float shoulder=Math.min(28*density,Math.max(12*density,(right-left)*.35f));depthX=Math.max(8*density,Math.min(topLeft-(float)(cutLeft*scale),topLeft-shoulder)-8*density);}
        p.setColor(0xffcbd6d5);p.setStrokeWidth(Math.max(.6f,density*.55f));
        c.drawLine(topLeft,top,topLeft,widthY-3*density,p);
        c.drawLine(topRight,top,topRight,widthY-3*density,p);
        c.drawLine(topLeft,top,depthX-3*density,top,p);
        c.drawLine(left,bottom,depthX-3*density,bottom,p);
        annotations.dimension(c,"trench:top-width",topLeft,widthY,topRight,widthY,width+leftRun+rightRun);
        if(leftRun>0||rightRun>0){annotations.dimension(c,"trench:bottom-width",left,bottom+12*density,right,bottom+12*density,width);annotations.drawLabel(c,String.format(java.util.Locale.GERMANY,"%.0f°",leftAngle),topLeft+5*density,top+18*density,0xffeeeeee);if(leftAngle!=rightAngle)annotations.drawLabel(c,String.format(java.util.Locale.GERMANY,"%.0f°",rightAngle),topRight-35*density,top+18*density,0xffeeeeee);}
        annotations.dimension(c,"trench:depth",depthX,top,depthX,bottom,depth);
        if(compactLabels&&!fillLayers.isEmpty())drawFillDimensions(c,steppedProfile==null?"single":steppedProfile.soles.get(0).id,topRight,bottom,density,fillLayers,depth);
        else if(civilProfile&&getWidth()/density>=280&&getHeight()/density>=220){
            float fillTop=top+(float)(Math.min(depth,deck+base)*scale);
            if(beddingTop-fillTop>18*density){
                float fillY=(fillTop+beddingTop)/2;
                float fillEdge=right+(topRight-right)*(bottom-fillY)/Math.max(1f,bottom-top);
                annotations.leader(c,"Verfüllung",fillEdge-4*density,fillY,fillEdge+12*density,fillY,0xffeeeeee);
            }
            if(bottom-beddingTop>3*density)annotations.leader(c,String.format(java.util.Locale.GERMANY,"Bettung %.2f m",(bottom-beddingTop)/scale),right-4*density,(beddingTop+bottom)/2,right+12*density,bottom-4*density,0xffeeeeee);
        }
        int[] colors={0xff174b49,0xff66552f,0xff27554b,0xff514060};
        p.setTextSize(12*getResources().getDisplayMetrics().scaledDensity);
        for(int i=0;i<pipes.size();i++){
            PipeLayout.Pipe pipe=pipes.get(i);
            float x=cx+(float)(pipe.offset*scale),y=bottom-(float)(pipe.centerHeight()*scale),r=(float)(pipe.diameter*scale/2);
            boolean conflict=Math.abs(pipe.offset)+pipe.diameter/2>width/2+1e-9||depth-pipe.bedding-pipe.diameter+1e-9<Math.max(minCover,pipe.minCover);
            for(int j=0;j<pipes.size();j++){
                if(i==j)continue;
                PipeLayout.Pipe other=pipes.get(j);
                double gap=PipeLayout.pairClearance(pipe,other);
                if(gap < -1e-9||(!PipeLayout.conduitPair(pipe,other)&&gap+1e-9<Math.max(minGap,Math.max(pipe.minGap,other.minGap))))conflict=true;
            }
            p.setStyle(Paint.Style.FILL);p.setColor(conflict?0xffd32f2f:colors[i%colors.length]);c.drawCircle(x,y,r,p);
            float inner=Math.max(0,r-(float)(pipe.wall*scale));
            p.setColor(0xff080c0d);c.drawCircle(x,y,inner,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(.7f,density*.7f));
            p.setColor(conflict?0xffff8a80:0xff28d5c7);c.drawCircle(x,y,r,p);
            if(inner>0)c.drawCircle(x,y,inner,p);
            p.setStyle(Paint.Style.FILL);
            if(technicalSheet){p.setColor(0xff949d9d);p.setStrokeWidth(Math.max(.7f,density*.5f));float axis=Math.min(r*.55f,5*density);c.drawLine(x-axis,y,x+axis,y,p);c.drawLine(x,y-axis,x,y+axis,p);}
            drawUtilityProtection(c,pipe,x,y-r,density,trench);
            String label=compactLabels?utilityNumber(i):pipe.name+(pipe.fixed?" [fix]":"");
            if(compactLabels)annotations.leader(c,label,x,y-r,x-p.measureText(label)/2,y-r-7*density,conflict?0xffff8a80:0xff28d5c7);
            else if(technicalSheet)annotations.leader(c,label,x+r,y,right+12*density,y-r-4*density,conflict?0xffff8a80:0xffeeeeee);
            else annotations.drawLabel(c,label,x-p.measureText(label)/2,y-r-4,conflict?0xffff8a80:compactLabels?0xff28d5c7:0xffeeeeee);
        }
        // Unconfirmed AR locations are visual-only and excluded from profilePipes(),
        // fill calculations, dimensions and quantity exports until explicitly placed.
        for(PipeLayout.Pipe pipe:pendingUtilities){
            double offset=pipe==pendingDrag?pendingOffset:pipe.offset,bedding=pipe==pendingDrag?pendingBedding:pipe.bedding;
            float x=cx+(float)(offset*scale),y=bottom-(float)((bedding+pipe.diameter/2)*scale),r=(float)(pipe.diameter*scale/2);
            p.setColor(0x66ffc45c);p.setStyle(Paint.Style.FILL);c.drawCircle(x,y,r,p);
            p.setColor(0xffffc45c);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1.5f,density));
            p.setPathEffect(new android.graphics.DashPathEffect(new float[]{4*density,3*density},0));
            c.drawCircle(x,y,r,p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);
            String label=(isCable(pipe)?"Kabel":"Rohr")+(pendingUnknownDiameters.contains(pipe.utilityId)?" · Ø / Lage prüfen":" · Lage prüfen");
            annotations.drawLabel(c,label,x-p.measureText(label)/2,y-r-5*density,0xffffc45c);
        }
        // Dimension the selected pipe while dragging, or the only pipe in the section.
        int selected=dragged>=0?dragged:(selectedPipe>=0?selectedPipe:(!compactLabels&&pipes.size()==1?0:-1));
        if(selected>=0&&selected<pipes.size()){
            PipeLayout.Pipe a=pipes.get(selected);
            float x=cx+(float)(a.offset*scale),y=bottom-(float)(a.centerHeight()*scale),r=(float)(a.diameter*scale/2);
            if(dragged>=0||selectedPipe>=0){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);p.setColor(0xff55c7b5);c.drawCircle(x,y,r+4,p);p.setStyle(Paint.Style.FILL);}
            annotations.dimension(c,pipeDimensionKey(selected)+":left",left,y,x-r,y,width/2+a.offset-a.diameter/2);
            annotations.dimension(c,pipeDimensionKey(selected)+":right",x+r,y,right,y,width/2-a.offset-a.diameter/2);
            annotations.dimension(c,pipeDimensionKey(selected)+":cover",x,top,x,y-r,depth-a.bedding-a.diameter);
            for(int j=0;j<pipes.size();j++){
                if(j==selected)continue;
                PipeLayout.Pipe b=pipes.get(j);
                double dx=b.offset-a.offset,dy=b.centerHeight()-a.centerHeight(),d=Math.hypot(dx,dy);
                if(d==0)continue;
                float ux=(float)(dx/d),uy=(float)(-dy/d);
                float bx=cx+(float)(b.offset*scale),by=bottom-(float)(b.centerHeight()*scale),br=(float)(b.diameter*scale/2);
                annotations.dimension(c,"gap:"+pipeDimensionKey(Math.min(selected,j))+":"+pipeDimensionKey(Math.max(selected,j)),x+ux*r,y+uy*r,bx-ux*br,by-uy*br,d-(a.diameter+b.diameter)/2);
            }
        }
        drawUtilityPreview(c,density);
    }
    private boolean hasConfiguredSoleFill(){
        for(List<FillLayerOrder.Layer> layers:soleFillLayers.values())if(!layers.isEmpty())return true;
        return false;
    }
    private void drawSteppedProfile(Canvas c,float density,float pad,boolean technicalSheet){
        SteppedTrenchGeometry g=steppedProfile;
        float fillGutter=compactLabels&&hasConfiguredSoleFill()?Math.min(88*density,getWidth()*.24f):0;
        scale=(float)Math.min((getWidth()-2*pad-fillGutter)/g.topWidth(),(getHeight()-3*pad)/g.maxDepth());
        if(!Float.isFinite(scale)||scale<=0)return;
        float origin=(getWidth()-fillGutter-(float)(g.topWidth()*scale))/2+(float)(g.leftRun()*scale);
        float top=pad,bottomY=top+(float)(g.maxDepth()*scale);
        cx=origin+(float)(g.bottomWidth()*scale/2);bottom=bottomY;
        if(viewportEnabled){applyViewport();origin=cx-(float)(g.bottomWidth()*scale/2);bottomY=bottom;top=bottom-(float)(g.maxDepth()*scale); }
        android.graphics.Path outline=new android.graphics.Path();boolean first=true;
        for(double[] point:g.outline()){
            float x=origin+(float)(point[0]*scale),y=top+(float)(point[1]*scale);
            if(first){outline.moveTo(x,y);first=false;}else outline.lineTo(x,y);
        }
        outline.close();
        touchTrench=new android.graphics.Path(outline);
        float left=origin-(float)(g.leftRun()*scale),right=origin+(float)((g.bottomWidth()+g.rightRun())*scale);
        ProfileMaterialRenderer.drawGroundContext(c,p,getWidth(),getHeight(),density,4*density,top,getWidth()-4*density,bottomY);
        c.save();c.clipPath(outline);
        boolean configured=hasConfiguredSoleFill();
        if(configured){p.setStyle(Paint.Style.FILL);p.setColor(0xff000000);c.drawRect(left,top,right,bottomY,p);}
        else texture(c,left,top,right,bottomY,ProfileMaterialRenderer.Pattern.BACKFILL);
        float deckY=top+(float)(Math.min(g.maxDepth(),deck)*scale),baseY=top+(float)(Math.min(g.maxDepth(),deck+base)*scale);
        if(!configured){
            texture(c,left,top,right,deckY,asphaltProfile?ProfileMaterialRenderer.Pattern.ASPHALT:ProfileMaterialRenderer.Pattern.GRAVEL);
            texture(c,left,deckY,right,baseY,ProfileMaterialRenderer.Pattern.GRAVEL);
        }
        double beddingCursor=0;
        for(int i=0;i<g.soles.size();i++){
            SteppedTrenchGeometry.Sole sole=g.soles.get(i);
            beddingCursor=g.soleStart(i);
            if(!configured&&sole.bedding>0){
                float a=origin+(float)(beddingCursor*scale),b=a+(float)(sole.width*scale);
                float y=top+(float)(sole.depth*scale),bedY=y-(float)(sole.bedding*scale);
                texture(c,a,bedY,b,y,ProfileMaterialRenderer.Pattern.SAND);
            }
            List<FillLayerOrder.Layer> layers=soleFillLayers.get(sole.id);
            if(!configured){float a=origin+(float)(g.soleStart(i)*scale),b=a+(float)(sole.width*scale),y=top+(float)(sole.depth*scale);materialHits.add(new MaterialHit(a,top,b,y,i,"Verfüllboden"));if(sole.bedding>0)materialHits.add(new MaterialHit(a,y-(float)(sole.bedding*scale),b,y,i,"Sandbettung"));}
            if(layers!=null&&!layers.isEmpty()){
                float a=origin+(float)(g.soleStart(i)*scale),b=a+(float)(sole.width*scale);
                // Match FillMaterialQuantities: outer slopes belong to the adjacent sole,
                // internal transitions belong to the deeper adjacent sole.
                if(i==0)a-=(float)(g.leftRun()*scale);
                else if(sole.depth>g.soles.get(i-1).depth)a-=(float)(g.transitionRun(i-1)*scale);
                if(i==g.soles.size()-1)b+=(float)(g.rightRun()*scale);
                else if(sole.depth>=g.soles.get(i+1).depth)b+=(float)(g.transitionRun(i)*scale);
                float y=top+(float)(sole.depth*scale);
                c.save();c.clipRect(a,top,b,y);
                // Keep the existing surface and bedding visible; clear only the
                // default backfill in the explicitly configured sole's middle zone.
                float clearTop=Math.min(y,baseY);
                float clearBottom=Math.max(clearTop,y-(float)(sole.bedding*scale));
                p.setStyle(Paint.Style.FILL);p.setColor(0xff000000);
                c.drawRect(a,clearTop,b,clearBottom,p);
                drawingSole=i;drawLayerStack(c,a,b,y,density,layers,sole.depth);
                c.restore();
            }
            beddingCursor+=sole.width;
        }
        c.restore();
        p.setColor(0xffcbd6d5);p.setStrokeWidth(Math.max(.7f,density*.7f));
        c.drawLine(4*density,top,getWidth()-4*density,top,p);
        ProfileMaterialRenderer.drawExcavationEdge(c,p,outline,density,top,bottomY,getWidth(),getHeight());
        p.setColor(0xff28d5c7);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1f,density));c.drawPath(outline,p);p.setStyle(Paint.Style.FILL);
        p.setTextSize(10*getResources().getDisplayMetrics().scaledDensity);
        annotations.dimension(c,"trench:top-width",left,top-pad*.4f,right,top-pad*.4f,g.topWidth());
        double x=0;
        for(int i=0;i<g.soles.size();i++){
            SteppedTrenchGeometry.Sole sole=g.soles.get(i);
            float a=origin+(float)(g.soleStart(i)*scale),b=a+(float)(sole.width*scale),y=top+(float)(sole.depth*scale);
            if(sole.id.equals(selectedSoleId)){p.setColor(0xff28d5c7);p.setStrokeWidth(3*density);c.drawLine(a,y,b,y,p);p.setStrokeWidth(density);}
            annotations.dimension(c,"sole:"+sole.id+":width",a,y+10*density,b,y+10*density,sole.width);
            String label=String.format(java.util.Locale.GERMANY,"S%d · %.2f m",i+1,sole.depth);
            annotations.drawLabel(c,label,(a+b-p.measureText(label))/2,Math.max(top+12*density,y-7*density),0xffeeeeee);
            x+=sole.width;
        }
        if(compactLabels&&configured){
            SteppedTrenchGeometry.Sole activeSole=g.soles.get(g.soles.size()-1);
            for(SteppedTrenchGeometry.Sole sole:g.soles)if(sole.id.equals(selectedSoleId)){activeSole=sole;break;}
            List<FillLayerOrder.Layer> layers=soleFillLayers.get(activeSole.id);
            if(layers!=null&&!layers.isEmpty())drawFillDimensions(c,activeSole.id,right,top+(float)(activeSole.depth*scale),density,layers,activeSole.depth);
        }
        // Existing pipes retain their absolute height above the deepest datum.
        // Mark pipes outside the excavation rather than silently relocating them.
        for(int i=0;i<pipes.size();i++){
            PipeLayout.Pipe pipe=pipes.get(i);float px=cx+(float)(pipe.offset*scale),py=bottomY-(float)(pipe.centerHeight()*scale),radius=(float)(pipe.diameter*scale/2);
            android.graphics.Path circle=new android.graphics.Path();circle.addCircle(px,py,radius,android.graphics.Path.Direction.CW);
            android.graphics.Path outside=new android.graphics.Path(circle);outside.op(outline,android.graphics.Path.Op.DIFFERENCE);
            boolean conflict=!outside.isEmpty()||g.maxDepth()-pipe.bedding-pipe.diameter+1e-9<Math.max(minCover,pipe.minCover);
            for(int j=0;j<pipes.size();j++){
                if(i==j)continue;
                PipeLayout.Pipe other=pipes.get(j);
                double gap=PipeLayout.pairClearance(pipe,other);
                if(gap < -1e-9||(!PipeLayout.conduitPair(pipe,other)&&gap+1e-9<Math.max(minGap,Math.max(pipe.minGap,other.minGap))))conflict=true;
            }
            p.setStyle(Paint.Style.FILL);p.setColor(conflict?0xff702626:0xff174b49);c.drawCircle(px,py,radius,p);
            float inner=Math.max(0,radius-(float)(pipe.wall*scale));
            p.setColor(0xff000000);c.drawCircle(px,py,inner,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(.7f,density*.7f));
            p.setColor(conflict?0xffff8a80:0xff28d5c7);c.drawCircle(px,py,radius,p);if(inner>0)c.drawCircle(px,py,inner,p);
            p.setColor(0xff949d9d);p.setStrokeWidth(Math.max(.5f,density*.5f));
            float axis=radius*.8f;c.drawLine(px-axis,py,px+axis,py,p);c.drawLine(px,py-axis,px,py+axis,p);
            p.setStyle(Paint.Style.FILL);
            drawUtilityProtection(c,pipe,px,py-radius,density,outline);
            String label=compactLabels?utilityNumber(i):pipe.name;
            if(compactLabels)annotations.leader(c,label,px,py-radius,px-p.measureText(label)/2,py-radius-7*density,conflict?0xffff8a80:0xff28d5c7);
            else annotations.drawLabel(c,label,px-p.measureText(label)/2,py-radius-3*density,conflict?0xffff8a80:0xffeeeeee);
            if(compactLabels&&(i==selectedPipe||i==dragged)){
                p.setStyle(Paint.Style.STROKE);p.setColor(0xff28d5c7);c.drawCircle(px,py,radius+4*density,p);p.setStyle(Paint.Style.FILL);
                annotations.dimension(c,pipeDimensionKey(i)+":cover",px,top,px,py-radius,g.maxDepth()-pipe.bedding-pipe.diameter);
            }
        }
    }
    private int hit(float x,float y){
        int best=-1;double distance=Double.POSITIVE_INFINITY;
        if(scale<=0)return best;
        for(int i=0;i<pipes.size();i++){
            PipeLayout.Pipe pipe=pipes.get(i);
            double d=Math.hypot(x-cx-pipe.offset*scale,y-bottom+pipe.centerHeight()*scale);
            if(d<=Math.max(pipe.diameter*scale/2,18*getResources().getDisplayMetrics().density)&&d<distance){best=i;distance=d;}
        }
        return best;
    }
    @Override public boolean onTouchEvent(MotionEvent event){

        if(solePreview!=null)return true;
        if(pendingUtilityTouch(event))return true;
        // A dimension owns its entire single-finger gesture, including small finger drift.
        if(compactLabels&&!viewportGesture&&!resetPressed&&handleDimensionTouch(event))return true;
        if(viewportTouch(event))return true;
        int action=event.getActionMasked();
        if(holdOpened&&action!=MotionEvent.ACTION_DOWN){RadialMenu.forwardHold(this,event);if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN){holdOpened=false;dragged=-1;original=null;moving=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);}return true;}
        if(action==MotionEvent.ACTION_MOVE){
            float slop=android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
            // Empty profile areas are not draggable: tolerate normal finger drift during the hold.
            if(dragged<0)slop=Math.max(slop,18*getResources().getDisplayMetrics().density);
            if(Math.hypot(event.getX()-startX,event.getY()-startY)>slop)removeCallbacks(openProfileHold);
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN)removeCallbacks(openProfileHold);
        switch(action){
            case MotionEvent.ACTION_DOWN:
                dragged=hit(event.getX(),event.getY());startX=event.getX();startY=event.getY();dragScale=scale;dragCx=cx;dragBottom=bottom;moving=false;
                original=dragged>=0?pipes.get(dragged):null;
                holdOpened=false;removeCallbacks(openProfileHold);if(profileHold!=null){postDelayed(openProfileHold,RadialMenu.HOLD_MS);if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);}
                if(dragged>=0&&move!=null&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                if(dragged>=0&&original!=null)pipes.set(dragged,original);
                dragged=-1;original=null;moving=false;invalidate();
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            case MotionEvent.ACTION_MOVE:
                if(original!=null&&!original.fixed&&move!=null&&dragScale>0){
                    float dx=event.getX()-startX,dy=event.getY()-startY;
                    if(Math.hypot(dx,dy)>android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop())moving=true;
                    if(moving){
                        double o=Math.round((original.offset+dx/dragScale)*1000)/1000.0;
                        double b=Math.max(0,Math.round((original.bedding-dy/dragScale)*1000)/1000.0);
                        pipes.set(dragged,original.withPosition(o,b));invalidate();
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                if(dragged>=0&&moving&&move!=null){
                    PipeLayout.Pipe target=pipes.get(dragged);pipes.set(dragged,original);invalidate();
                    move.move(dragged,target.offset,target.bedding);
                }else if(dragged>=0&&compactLabels){toggleLegendPipe(dragged);performClick();}
                else if(dragged>=0&&selection!=null){selection.select(dragged);performClick();}
                else if(Math.hypot(event.getX()-startX,event.getY()-startY)<=android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop()&&event.getEventTime()-event.getDownTime()<RadialMenu.HOLD_MS){if(compactLabels&&selectedPipe>=0)setSelectedPipe(-1);else tapMaterial(event.getX(),event.getY());performClick();}
                break;
            case MotionEvent.ACTION_CANCEL:
                if(dragged>=0&&original!=null){pipes.set(dragged,original);invalidate();}
                break;
            default:return true;
        }
        dragged=-1;original=null;moving=false;invalidate();
        if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
        return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
