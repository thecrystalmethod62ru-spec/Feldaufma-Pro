package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.List;

public final class PipeLayout {
    // Numerical tolerance in metres; prevents false warnings at exact boundaries.
    private static final double EPS = 1e-9;
    public static final class Pipe {
        public final String name;
        public final String soleId;
        public final String utilityId;
        public final String catalogKey;
        public final boolean fixed;
        public final double offset, diameter, wall, bedding, minGap, minCover;
        public Pipe(String name,double offset,double diameter,double wall,double bedding){
            this(name,offset,diameter,wall,bedding,0,0);
        }
        public Pipe(String name,double offset,double diameter,double wall,double bedding,double minGap,double minCover){
            this(name,offset,diameter,wall,bedding,minGap,minCover,false);
        }
        public Pipe(String name,double offset,double diameter,double wall,double bedding,double minGap,double minCover,boolean fixed){
            this(name,offset,diameter,wall,bedding,minGap,minCover,fixed,null);
        }
        public Pipe(String name,double offset,double diameter,double wall,double bedding,double minGap,double minCover,boolean fixed,String soleId){
            this(name,offset,diameter,wall,bedding,minGap,minCover,fixed,soleId,null);
        }
        public Pipe(String name,double offset,double diameter,double wall,double bedding,double minGap,double minCover,boolean fixed,String soleId,String utilityId){
            this(name,offset,diameter,wall,bedding,minGap,minCover,fixed,soleId,utilityId,null);
        }
        public Pipe(String name,double offset,double diameter,double wall,double bedding,double minGap,double minCover,boolean fixed,String soleId,String utilityId,String catalogKey){
            this.catalogKey=catalogKey==null||catalogKey.trim().isEmpty()?null:catalogKey;
            this.utilityId=utilityId==null||utilityId.trim().isEmpty()?null:utilityId;
            this.soleId=soleId==null||soleId.trim().isEmpty()?null:soleId;
            this.fixed=fixed;
            if(!Double.isFinite(minGap)||minGap<0||!Double.isFinite(minCover)||minCover<0)throw new IllegalArgumentException("Ungültige Rohrgrenzwerte");
            this.minGap=minGap;this.minCover=minCover;
            if(name==null||name.trim().isEmpty()||!Double.isFinite(offset))
                throw new IllegalArgumentException("Ungültige Rohrbezeichnung oder Lage");
            new PipeSection(0,1,bedding,diameter,wall);
            this.name=name;this.offset=offset;this.diameter=diameter;this.wall=wall;this.bedding=bedding;
        }
        public Pipe withPosition(double offset,double bedding){
            return new Pipe(name,offset,diameter,wall,bedding,minGap,minCover,fixed,soleId,utilityId,catalogKey);
        }
        public Pipe withUtilityId(String id){
            return new Pipe(name,offset,diameter,wall,bedding,minGap,minCover,fixed,soleId,id,catalogKey);
        }
        public double centerHeight(){return bedding+diameter/2;}
        public PipeSection section(double ground,double depth){return new PipeSection(ground,depth,bedding,diameter,wall);}
    }
    static boolean conduitPair(Pipe a,Pipe b){
        return a.utilityId!=null&&a.utilityId.startsWith("schutzrohr:")&&a.utilityId.equals(b.utilityId)
            &&(a.name.startsWith("Kabelschutzrohr")!=b.name.startsWith("Kabelschutzrohr"));
    }
    static double pairClearance(Pipe a,Pipe b){
        double distance=Math.hypot(a.offset-b.offset,a.centerHeight()-b.centerHeight());
        if(conduitPair(a,b)){
            Pipe conduit=a.name.startsWith("Kabelschutzrohr")?a:b;
            Pipe cable=conduit==a?b:a;
            return conduit.diameter/2-conduit.wall-cable.diameter/2-distance;
        }
        return distance-(a.diameter+b.diameter)/2;
    }
    /** Signed clear distances in metres; negative values indicate overlap. */
    public static List<String> dimensions(List<Pipe> pipes,double width,double depth){
        warnings(pipes,width,depth,0);
        List<String> result=new ArrayList<>();
        for(int i=0;i<pipes.size();i++){
            Pipe a=pipes.get(i);
            double radius=a.diameter/2;
            result.add(a.name+": Wand links "+metres(width/2+a.offset-radius)
                +" | rechts "+metres(width/2-a.offset-radius)
                +" | Überdeckung "+metres(depth-a.bedding-a.diameter));
            for(int j=0;j<i;j++){
                Pipe b=pipes.get(j);
                double gap=pairClearance(a,b);
                result.add(b.name+" / "+a.name+": lichter Abstand "+metres(gap));
            }
        }
        return result;
    }
    private static String metres(double value){
        return String.format(java.util.Locale.GERMANY,"%.3f m",value);
    }
    public static List<String> warnings(List<Pipe> pipes,double width,double depth,double clearance){
        return warnings(pipes,width,depth,clearance,0);
    }
    public static List<String> warnings(List<Pipe> pipes,double width,double depth,double clearance,double minCover){
        if(!Double.isFinite(minCover)||minCover<0)throw new IllegalArgumentException("Ungültige Mindestüberdeckung");
        if(!Double.isFinite(width)||width<=0||!Double.isFinite(depth)||depth<=0||!Double.isFinite(clearance)||clearance<0)
            throw new IllegalArgumentException("Ungültige Grabenmaße");
        List<String> result=new ArrayList<>();
        for(int i=0;i<pipes.size();i++){
            Pipe a=pipes.get(i);
            if(Math.abs(a.offset)+a.diameter/2>width/2+EPS)result.add(a.name+": außerhalb der Grabenbreite");
            if(a.bedding+a.diameter>depth+EPS)result.add(a.name+": oberhalb GOK");
            else if(depth-a.bedding-a.diameter+EPS<Math.max(minCover,a.minCover))result.add(a.name+": Mindestüberdeckung unterschritten");
            for(int j=0;j<i;j++){
                Pipe b=pipes.get(j);
                double gap=pairClearance(a,b);
                if(gap < -EPS)result.add(a.name+" / "+b.name+": Rohrüberschneidung");
                else if(!conduitPair(a,b)&&gap+EPS<Math.max(clearance,Math.max(a.minGap,b.minGap)))result.add(a.name+" / "+b.name+": Mindestabstand unterschritten");
            }
        }
        return result;
    }

    /** Place movable pipes around locked positions, retaining their list indices. */
    private static List<Pipe> proposeAroundFixed(List<Pipe> pipes, double width, double depth,
            double clearance, double minCover, boolean allowLayers) {
        List<Pipe> placed = new ArrayList<>();
        for (Pipe pipe : pipes) {
            if (pipe.fixed) placed.add(pipe);
        }
        if (!warnings(placed, width, depth, clearance, minCover).isEmpty()) return new ArrayList<>();
        if (warnings(pipes, width, depth, clearance, minCover).isEmpty()) return new ArrayList<>(pipes);

        List<Pipe> result = new ArrayList<>(pipes);
        for (int i = 0; i < pipes.size(); i++) {
            Pipe pipe = pipes.get(i);
            if (pipe.fixed) continue;
            java.util.SortedSet<Double> floors = new java.util.TreeSet<>();
            floors.add(pipe.bedding);
            if (allowLayers) {
                for (Pipe other : placed) {
                    double gap = Math.max(clearance, Math.max(pipe.minGap, other.minGap));
                    floors.add(Math.max(pipe.bedding, other.bedding + other.diameter + gap));
                }
            }
            Pipe chosen = null;
            double radius = pipe.diameter / 2;
            for (double floor : floors) {
                if (floor + pipe.diameter + Math.max(minCover, pipe.minCover) > depth + EPS) break;
                List<Double> offsets = new ArrayList<>();
                offsets.add(pipe.offset);
                offsets.add((pipe.diameter - width) / 2);
                offsets.add((width - pipe.diameter) / 2);
                for (Pipe other : placed) {
                    double gap = Math.max(clearance, Math.max(pipe.minGap, other.minGap));
                    double distance = radius + other.diameter / 2 + gap;
                    double dy = Math.abs(floor + radius - other.centerHeight());
                    if (dy >= distance) continue;
                    double dx = Math.sqrt((distance - dy) * (distance + dy));
                    offsets.add(other.offset - dx);
                    offsets.add(other.offset + dx);
                }
                offsets.sort(java.util.Comparator.comparingDouble(x -> Math.abs(x - pipe.offset)));
                for (double offset : offsets) {
                    if (Math.abs(offset) + radius > width / 2 + EPS) continue;
                    boolean fits = true;
                    for (Pipe other : placed) {
                        double gap = Math.max(clearance, Math.max(pipe.minGap, other.minGap));
                        if (Math.hypot(offset - other.offset, floor + radius - other.centerHeight())
                                + EPS < radius + other.diameter / 2 + gap) {
                            fits = false;
                            break;
                        }
                    }
                    if (fits) {
                        chosen = pipe.withPosition(offset,floor);
                        break;
                    }
                }
                if (chosen != null) break;
            }
            if (chosen == null) return new ArrayList<>();
            result.set(i, chosen);
            placed.add(chosen);
        }
        return result;
    }

    /** Proposes a centered single-row layout, preserving each pipe's bedding.
     * Returns an empty list if this conservative arrangement cannot satisfy the limits.
     * Does not modify the input list.
     */
    public static List<Pipe> proposeRow(List<Pipe> pipes,double width,double depth,double clearance,double minCover){
        warnings(pipes,width,depth,clearance,minCover);
        // Never split a conduit assembly in automatic rearrangement.
        for(Pipe a:pipes)if(a.utilityId!=null&&a.utilityId.startsWith("schutzrohr:"))
            return warnings(pipes,width,depth,clearance,minCover).isEmpty()?new ArrayList<>(pipes):new ArrayList<>();
        for(Pipe a:pipes)if(a.fixed)return proposeAroundFixed(pipes,width,depth,clearance,minCover,false);
        List<Pipe> result=new ArrayList<>();
        double total=0;
        for(int i=0;i<pipes.size();i++){
            Pipe a=pipes.get(i);
            total+=a.diameter;
            if(i>0)total+=Math.max(clearance,Math.max(a.minGap,pipes.get(i-1).minGap));
        }
        if(total>width+EPS)return result;
        double cursor=-total/2;
        for(int i=0;i<pipes.size();i++){
            Pipe a=pipes.get(i);
            if(i>0)cursor+=Math.max(clearance,Math.max(a.minGap,pipes.get(i-1).minGap));
            result.add(a.withPosition(cursor+a.diameter/2,a.bedding));
            cursor+=a.diameter;
        }
        if(!warnings(result,width,depth,clearance,minCover).isEmpty())return new ArrayList<>();
        return result;
    }

    /** Conservative shelf layout; existing bedding is a lower bound, never reduced. */
    public static List<Pipe> proposeLayers(List<Pipe> pipes,double width,double depth,double clearance,double minCover){
        warnings(pipes,width,depth,clearance,minCover);
        // Never split a conduit assembly in automatic rearrangement.
        for(Pipe a:pipes)if(a.utilityId!=null&&a.utilityId.startsWith("schutzrohr:"))
            return warnings(pipes,width,depth,clearance,minCover).isEmpty()?new ArrayList<>(pipes):new ArrayList<>();
        for(Pipe a:pipes)if(a.fixed)return proposeAroundFixed(pipes,width,depth,clearance,minCover,true);
        List<Pipe> result=new ArrayList<>();
        double gap=clearance;
        for(Pipe a:pipes)gap=Math.max(gap,a.minGap);
        double cursor=-width/2, floor=0, top=0;
        for(Pipe a:pipes){
            if(a.diameter>width+EPS)return new ArrayList<>();
            if(cursor+a.diameter>width/2+EPS){
                floor=top+gap;cursor=-width/2;
            }
            double bedding=Math.max(floor,a.bedding);
            if(bedding+a.diameter+Math.max(minCover,a.minCover)>depth+EPS)return new ArrayList<>();
            result.add(a.withPosition(cursor+a.diameter/2,bedding));
            top=Math.max(top,bedding+a.diameter);
            cursor+=a.diameter+gap;
        }
        if(!warnings(result,width,depth,clearance,minCover).isEmpty())return new ArrayList<>();
        return result;
    }
}
