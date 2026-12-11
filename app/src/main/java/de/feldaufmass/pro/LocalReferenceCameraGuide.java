package de.feldaufmass.pro;

/** Advisory only: never changes the pose solver, acceptance gate or measurements. */
final class LocalReferenceCameraGuide {
    // Float quaternion rounding can move an exact 45-degree view a few
    // nanoradians across the advisory boundary. Never used for pose acceptance.
    private static final double MAX_SAVED_VIEW_ANGLE=Math.toRadians(45)+1e-7;
    private double heading=Double.NaN;
    private double x,y,z;
    private int matches=-1;
    private long timestamp=-1;
    private String direction="";
    private final ArCameraDirectionLearning directionLearning=new ArCameraDirectionLearning();
    void reset(){heading=Double.NaN;matches=-1;timestamp=-1;direction="";clearAnchor();directionLearning.reset();}
    static double heading(float[] q){
        if(q==null||q.length!=4)return Double.NaN;
        double x=q[0],y=q[1],z=q[2],w=q[3];
        double norm=Math.sqrt(x*x+y*y+z*z+w*w);
        if(!Double.isFinite(norm)||norm<1e-6)return Double.NaN;
        x/=norm;y/=norm;z/=norm;w/=norm;
        double fx=-2*(x*z+w*y),fz=-(1-2*(x*x+y*y));
        // Horizontal heading is unreliable when looking almost straight down/up.
        return Math.hypot(fx,fz)<0.35?Double.NaN:Math.atan2(fx,-fz);
    }
    static double turn(double from,double to){
        return Math.atan2(Math.sin(to-from),Math.cos(to-from));
    }
    String observe(long time,float[] position,float[] quaternion,int features,int count,
                   boolean candidate,boolean clustered){
        double current=heading(quaternion);
        directionLearning.observe(time,position,current,features,count,candidate,clustered);
        double dx=position[0]-x,dy=position[1]-y,dz=position[2]-z;
        double delta=turn(heading,current);
        boolean comparable=timestamp>=0&&time>timestamp&&time-timestamp<=8_000_000_000L
            &&dx*dx+dy*dy+dz*dz<=0.16&&matches>=0&&count>=0
            &&Double.isFinite(delta)&&Math.abs(delta)>=Math.toRadians(5)
            &&Math.abs(delta)<=Math.toRadians(35);
        direction="";
        if(comparable&&!candidate&&!clustered&&features>=80){
            int improvement=count-matches;
            if(improvement>=Math.max(3,(int)Math.ceil(matches*0.25))
                    &&directionLearning.allow(time,position,current,delta>0?1:-1))
                direction=delta>0?"Vorsichtig weiter nach rechts schwenken":"Vorsichtig weiter nach links schwenken";
        }
        heading=current;x=position[0];y=position[1];z=position[2];timestamp=time;matches=count;
        if(candidate)return "Kamera ruhig halten – Position wird bestätigt";
        if(features<80)return "Strukturierte, feste Umgebung anvisieren";
        if(clustered)return "Mehr Umgebung erfassen – Merkmale breiter verteilen";
        if(!direction.isEmpty())return direction;
        return "Kamera langsam schwenken – feste Orientierungspunkte suchen";
    }
    // Record only a directional hint actually shown for a current analysed
    // frame. Image-quality/fast-motion overrides must not create trials.
    void issuedDirection(long time,float[] position,double current,int features,int count,String hint){
        if(hint==null||hint.contains("gespeicherter Blickwinkel"))return;
        int side=hint.startsWith("Vorsichtig weiter nach rechts")?1:
                hint.startsWith("Vorsichtig weiter nach links")?-1:0;
        if(side!=0)directionLearning.issued(time,position,current,features,count,side);
    }
    // Refresh local map quality within a grid cell as well as across its edge.
    // 1.5 m is an advisory sampling interval, not a measurement tolerance.
    static boolean qualityRefreshNeeded(float[] sampled,float[] current){
        if(sampled==null||current==null||sampled.length!=3||current.length!=3)return true;
        double dx=(double)current[0]-sampled[0],dy=(double)current[1]-sampled[1],dz=(double)current[2]-sampled[2];
        double d=dx*dx+dy*dy+dz*dz;
        return !Double.isFinite(d)||d>=2.25;
    }
    // Prefer a small turn towards the less represented local viewing angle.
    // Nearby recorded poses only; no prediction of features outside the image.
    static String missingViewHint(java.util.List<float[]> views,float[] position,float[] quaternion){
        if(views==null||position==null||position.length!=3||quaternion==null||quaternion.length!=4)return "";
        double current=heading(quaternion);
        if(!Double.isFinite(current))return "";
        double left=Math.toRadians(45),right=left;
        int local=0;
        for(float[] v:views){
            if(v==null||v.length!=7)continue;
            double dx=v[0]-position[0],dy=v[1]-position[1],dz=v[2]-position[2];
            double d=dx*dx+dy*dy+dz*dz;
            if(!Double.isFinite(d)||d>.75*.75)continue;
            double h=heading(new float[]{v[3],v[4],v[5],v[6]});
            if(!Double.isFinite(h))continue;
            local++;
            left=Math.min(left,Math.abs(turn(current-Math.toRadians(25),h)));
            right=Math.min(right,Math.abs(turn(current+Math.toRadians(25),h)));
        }
        if(local<2||Math.abs(left-right)<Math.toRadians(12)
                ||Math.max(left,right)<Math.toRadians(15))return "";
        return right>left?"Vorsichtig nach rechts schwenken – weiterer Blickwinkel":
                "Vorsichtig nach links schwenken – weiterer Blickwinkel";
    }
    // Capture guidance is intentionally limited to explicit capture outcomes.
    // Throttling and successful frames must not be shown as scanning failures.
    static String captureHint(String diagnostic,boolean strongReference){
        if(diagnostic==null)return "";
        if(diagnostic.startsWith("Vorsichtig nach ")&&diagnostic.endsWith(" – weiterer Blickwinkel"))
            return strongReference?"":diagnostic;
        if(diagnostic.startsWith("Anderen Blickwinkel"))
            return strongReference?"":"Anderen Blickwinkel aufnehmen – langsam seitlich bewegen";
        if(diagnostic.startsWith("Nur ")){
            for(String hint:new String[]{"Mehr Licht oder hellere Struktur anvisieren",
                    "Blendung vermeiden – Blickwinkel ändern",
                    "Kontrastreiche, feste Struktur anvisieren",
                    "Kamera ruhig halten – Bild wirkt unscharf oder strukturarm"})
                if(diagnostic.endsWith(hint))return hint;
            if(diagnostic.contains("strukturierte Fläche"))return "Strukturierte, feste Umgebung anvisieren";
            return "Langsam seitlich bewegen – Oberfläche im Bild halten";
        }
        if(diagnostic.startsWith("Erweiterung verworfen"))
            return "Zuletzt bestätigten Bereich erneut anvisieren";
        return "";
    }
    // The overlay is advisory: never use its colour or icon as a pose gate.
    enum Cue { NONE, LEFT, RIGHT, SLOW, HOLD, SEARCH }
    static Cue cue(String hint,boolean fastMotion){
        if(fastMotion)return Cue.SLOW;
        if(hint==null||hint.isEmpty())return Cue.NONE;
        if(hint.startsWith("Vorsichtig weiter nach links")
                ||hint.equals("Vorsichtig nach links schwenken – weiterer Blickwinkel"))return Cue.LEFT;
        if(hint.startsWith("Vorsichtig weiter nach rechts")
                ||hint.equals("Vorsichtig nach rechts schwenken – weiterer Blickwinkel"))return Cue.RIGHT;
        if(hint.startsWith("Kamera ruhig halten")||hint.startsWith("Bekannten Blickwinkel halten"))return Cue.HOLD;
        return Cue.SEARCH;
    }
    static boolean directionalFresh(long analysedTime,long liveTime,double analysed,double current){
        return analysedTime>0&&liveTime>=analysedTime&&liveTime-analysedTime<=2_500_000_000L
            &&Double.isFinite(analysed)&&Double.isFinite(current)
            &&Math.abs(turn(analysed,current))<=Math.toRadians(10);
    }
    // A provisional HOLD cue must describe the live view, not a pose from
    // an old frame. This does not invalidate the independent solver result.
    static boolean isImageHint(String hint){
        return "Mehr Licht oder hellere Struktur anvisieren".equals(hint)
            ||"Blendung vermeiden – Blickwinkel ändern".equals(hint)
            ||"Kontrastreiche, feste Struktur anvisieren".equals(hint)
            ||"Kamera ruhig halten – Bild wirkt unscharf oder strukturarm".equals(hint);
    }
    static String recoveryImageHint(String normal,String imageHint,boolean candidate,
                                    long analysedTime,long liveTime,double analysed,double current,
                                    float[] analysedPosition,float[] livePosition){
        return !candidate&&isImageHint(imageHint)
            &&holdFresh(analysedTime,liveTime,analysed,current,analysedPosition,livePosition)
            ?imageHint:normal;
    }
    static boolean holdFresh(long analysedTime,long liveTime,double analysed,double current,
                             float[] analysedPosition,float[] livePosition){
        if(!directionalFresh(analysedTime,liveTime,analysed,current)
                ||analysedPosition==null||livePosition==null
                ||analysedPosition.length!=3||livePosition.length!=3)return false;
        double dx=livePosition[0]-analysedPosition[0],dy=livePosition[1]-analysedPosition[1],
                dz=livePosition[2]-analysedPosition[2];
        return dx*dx+dy*dy+dz*dz<=0.35*0.35;
    }
    // Pick a nearby saved camera orientation, not a guessed object location.
    // Avoid large turns and views captured from a different physical position.
    static double savedHeading(java.util.List<float[]> views,double[] position,double current){
        if(!Double.isFinite(current)||views==null||position==null||position.length!=3)return Double.NaN;
        double best=Double.POSITIVE_INFINITY,selected=Double.NaN;
        for(float[] view:views){
            if(view==null||view.length!=7)continue;
            double dx=view[0]-position[0],dy=view[1]-position[1],dz=view[2]-position[2];
            double d=dx*dx+dy*dy+dz*dz;
            if(!Double.isFinite(d)||d>0.75*0.75)continue;
            double target=heading(new float[]{view[3],view[4],view[5],view[6]});
            double angle=Math.abs(turn(current,target));
            if(!Double.isFinite(angle)||angle>MAX_SAVED_VIEW_ANGLE)continue;
            double score=d+angle*angle;
            if(score<best){best=score;selected=target;}
        }
        return selected;
    }
    // Prefer a nearby recorded orientation with more spatially distributed
    // reliable landmarks in its approximate horizontal viewing cone.
    // These are potential witnesses, not a visibility/occlusion prediction.
    // At most seven candidate headings, using only the already loaded map.
    static double supportedHeading(java.util.List<float[]> views,double[] position,double current,
            java.util.List<org.opencv.core.Point3> points,java.util.function.IntPredicate reliable){
        double fallback=savedHeading(views,position,current);
        if(!Double.isFinite(fallback)||points==null||points.size()>3000||reliable==null)return fallback;
        double[] targets=new double[7],cost=new double[7];
        java.util.Arrays.fill(targets,Double.NaN);java.util.Arrays.fill(cost,Double.POSITIVE_INFINITY);
        for(float[] view:views){
            if(view==null||view.length!=7)continue;
            double dx=view[0]-position[0],dy=view[1]-position[1],dz=view[2]-position[2];
            double d=dx*dx+dy*dy+dz*dz;
            if(!Double.isFinite(d)||d>.75*.75)continue;
            double target=heading(new float[]{view[3],view[4],view[5],view[6]});
            double angle=turn(current,target);
            if(!Double.isFinite(angle)||Math.abs(angle)>MAX_SAVED_VIEW_ANGLE)continue;
            int bin=Math.max(0,Math.min(6,(int)Math.round(Math.toDegrees(angle)/15)+3));
            double score=d+angle*angle;
            if(score<cost[bin]){cost[bin]=score;targets[bin]=target;}
        }
        java.util.List<java.util.Map<String,org.opencv.core.Point3>> cells=new java.util.ArrayList<>();
        for(int i=0;i<targets.length;i++)cells.add(new java.util.HashMap<>());
        java.util.Map<String,org.opencv.core.Point3> fallbackCells=new java.util.HashMap<>();
        for(int i=0;i<points.size();i++){
            if(!reliable.test(i))continue;
            org.opencv.core.Point3 p=points.get(i);
            if(p==null)continue;
            double dx=p.x-position[0],dy=p.y-position[1],dz=p.z-position[2];
            double d=dx*dx+dy*dy+dz*dz;
            if(!Double.isFinite(d)||d<.2*.2||d>8*8||Math.hypot(dx,dz)<.2)continue;
            double bearing=Math.atan2(dx,-dz);
            String key=LocalReferenceSelection.cell(p,.25);
            if(Math.abs(turn(fallback,bearing))<=Math.toRadians(30))fallbackCells.putIfAbsent(key,p);
            for(int j=0;j<targets.length;j++)if(Double.isFinite(targets[j])
                    &&Math.abs(turn(targets[j],bearing))<=Math.toRadians(30))cells.get(j).putIfAbsent(key,p);
        }
        int base=fallbackCells.size(),best=base;double selected=fallback;
        double baseDiversity=volumeProxy(fallbackCells.values());
        double bestDiversity=baseDiversity,selectedVolume=Double.NaN;
        for(int j=0;j<targets.length;j++){
            int n=cells.get(j).size();
            double diversity=volumeProxy(cells.get(j).values());
            // A well-populated three-dimensional view can be preferable to
            // a denser wall. This ranks advisory camera directions only.
            if(n>=12&&4L*n>=3L*base&&diversity>=.02
                    &&diversity>=baseDiversity+.015&&diversity>=2*baseDiversity
                    &&diversity>bestDiversity){
                bestDiversity=diversity;selectedVolume=targets[j];
            }
            // Retain the former density fallback unless it discards most
            // of the volumetric support already present in the nearest view.
            if(n>=8&&n>=base+4&&4L*n>=5L*base&&n>best
                    &&diversity>=.5*baseDiversity){best=n;selected=targets[j];}
        }
        return Double.isFinite(selectedVolume)?selectedVolume:selected;
    }

    /** Scale-independent covariance volume, one point per occupied cell.
     * Zero for planar/collinear support; positive for volumetric spread.
     * Not a robust plane fit, an occlusion predictor or an accuracy gate.
     */
    static double volumeProxy(java.util.Collection<org.opencv.core.Point3> points){
        if(points==null||points.size()<12)return 0;
        double x=0,y=0,z=0;
        for(org.opencv.core.Point3 p:points){
            if(!Double.isFinite(p.x)||!Double.isFinite(p.y)||!Double.isFinite(p.z))return 0;
            x+=p.x;y+=p.y;z+=p.z;
        }
        int n=points.size();x/=n;y/=n;z/=n;
        double xx=0,yy=0,zz=0,xy=0,xz=0,yz=0;
        for(org.opencv.core.Point3 p:points){
            double a=p.x-x,b=p.y-y,c=p.z-z;
            xx+=a*a;yy+=b*b;zz+=c*c;xy+=a*b;xz+=a*c;yz+=b*c;
        }
        double mean=(xx+yy+zz)/3;
        if(!Double.isFinite(mean)||mean<=1e-12)return 0;
        xx/=mean;yy/=mean;zz/=mean;xy/=mean;xz/=mean;yz/=mean;
        double determinant=xx*(yy*zz-yz*yz)-xy*(xy*zz-yz*xz)+xz*(xy*yz-yy*xz);
        return Double.isFinite(determinant)?Math.max(0,Math.min(1,determinant)):0;
    }
    private long anchorTime=-1;
    private double anchorHeading=Double.NaN;
    private float[] anchorPosition;
    private boolean anchorHolding;
    void clearAnchor(){anchorTime=-1;anchorHeading=Double.NaN;anchorPosition=null;anchorHolding=false;}
    void rememberAnchor(long time,float[] position,double target){
        if(!Double.isFinite(target)||position==null||position.length!=3
                ||!Float.isFinite(position[0])||!Float.isFinite(position[1])||!Float.isFinite(position[2])){
            clearAnchor();return;
        }
        anchorTime=time;anchorHeading=target;anchorPosition=position.clone();anchorHolding=false;
    }
    String anchorHint(long time,float[] position,double current){
        if(anchorPosition==null)return "";
        if(position==null||position.length!=3){clearAnchor();return "";}
        if(time<anchorTime||time-anchorTime>4_000_000_000L||!Double.isFinite(current)){
            clearAnchor();return "";
        }
        double dx=position[0]-anchorPosition[0],dy=position[1]-anchorPosition[1],dz=position[2]-anchorPosition[2];
        double distance=dx*dx+dy*dy+dz*dz;
        if(!Double.isFinite(distance)||distance>0.35*0.35){clearAnchor();return "";}
        double angle=turn(current,anchorHeading);
        if(Math.abs(angle)>Math.toRadians(60)){clearAnchor();return "";}
        // Enter the hold zone at 8 degrees, leave at 12. Small camera
        // movements near the boundary no longer flicker between arrow and pause.
        anchorHolding=Math.abs(angle)<Math.toRadians(anchorHolding?12:8);
        if(anchorHolding)return "Bekannten Blickwinkel halten – Position erneut prüfen";
        return angle>0?"Vorsichtig weiter nach rechts schwenken – gespeicherter Blickwinkel":
            "Vorsichtig weiter nach links schwenken – gespeicherter Blickwinkel";
    }
    static boolean movingTooFast(long previousTime,float[] previous,long time,float[] current){
        double seconds=(time-previousTime)/1e9;
        if(previousTime<=0||seconds<0.015||seconds>0.5
                ||previous==null||current==null||previous.length!=4||current.length!=4)return false;
        double dot=0,a=0,b=0;
        for(int i=0;i<4;i++){dot+=(double)previous[i]*current[i];a+=(double)previous[i]*previous[i];b+=(double)current[i]*current[i];}
        if(!Double.isFinite(a)||!Double.isFinite(b)||a<1e-12||b<1e-12)return false;
        double angle=2*Math.acos(Math.min(1,Math.abs(dot)/Math.sqrt(a*b)));
        return angle/seconds>Math.toRadians(75);
    }
}
