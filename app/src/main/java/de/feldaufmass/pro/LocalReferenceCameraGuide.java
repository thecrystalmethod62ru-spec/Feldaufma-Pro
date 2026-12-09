package de.feldaufmass.pro;

/** Advisory only: never changes the pose solver, acceptance gate or measurements. */
final class LocalReferenceCameraGuide {
    private double heading=Double.NaN;
    private double x,y,z;
    private int matches=-1;
    private long timestamp=-1;
    private String direction="";
    void reset(){heading=Double.NaN;matches=-1;timestamp=-1;direction="";}
    static double heading(float[] q){
        double x=q[0],y=q[1],z=q[2],w=q[3];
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
        double dx=position[0]-x,dy=position[1]-y,dz=position[2]-z;
        double delta=turn(heading,current);
        boolean comparable=timestamp>=0&&time>timestamp&&time-timestamp<=8_000_000_000L
            &&dx*dx+dy*dy+dz*dz<=0.16&&matches>=0&&count>=0
            &&Double.isFinite(delta)&&Math.abs(delta)>=Math.toRadians(5)
            &&Math.abs(delta)<=Math.toRadians(35);
        direction="";
        if(comparable&&!candidate&&!clustered&&features>=80){
            int improvement=count-matches;
            if(improvement>=Math.max(3,(int)Math.ceil(matches*0.25)))
                direction=delta>0?"Vorsichtig weiter nach rechts schwenken":"Vorsichtig weiter nach links schwenken";
        }
        heading=current;x=position[0];y=position[1];z=position[2];timestamp=time;matches=count;
        if(candidate)return "Kamera ruhig halten – Position wird bestätigt";
        if(features<80)return "Strukturierte, feste Umgebung anvisieren";
        if(clustered)return "Mehr Umgebung erfassen – Merkmale breiter verteilen";
        if(!direction.isEmpty())return direction;
        return "Kamera langsam schwenken – feste Orientierungspunkte suchen";
    }
    // The overlay is advisory: never use its colour or icon as a pose gate.
    enum Cue { NONE, LEFT, RIGHT, SLOW, HOLD, SEARCH }
    static Cue cue(String hint,boolean fastMotion){
        if(fastMotion)return Cue.SLOW;
        if(hint==null||hint.isEmpty())return Cue.NONE;
        if(hint.startsWith("Vorsichtig weiter nach links"))return Cue.LEFT;
        if(hint.startsWith("Vorsichtig weiter nach rechts"))return Cue.RIGHT;
        if(hint.startsWith("Kamera ruhig halten"))return Cue.HOLD;
        return Cue.SEARCH;
    }
    static boolean directionalFresh(long analysedTime,long liveTime,double analysed,double current){
        return analysedTime>0&&liveTime>=analysedTime&&liveTime-analysedTime<=2_500_000_000L
            &&Double.isFinite(analysed)&&Double.isFinite(current)
            &&Math.abs(turn(analysed,current))<=Math.toRadians(10);
    }
    static boolean movingTooFast(long previousTime,float[] previous,long time,float[] current){
        double seconds=(time-previousTime)/1e9;
        if(previousTime<=0||seconds<0.015||seconds>0.5)return false;
        double dot=0;for(int i=0;i<4;i++)dot+=previous[i]*current[i];
        double angle=2*Math.acos(Math.min(1,Math.abs(dot)));
        return angle/seconds>Math.toRadians(75);
    }
}
