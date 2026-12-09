package de.feldaufmass.pro;

/** Cumulative overlap diagnostic, not a calibrated measurement uncertainty.
 * A zero seed means relative to the original map, not absolute survey accuracy.
 * Missing historical evidence remains unknown rather than being invented. */
final class LocalReferenceChainRisk {
    static final LocalReferenceChainRisk SEED=new LocalReferenceChainRisk(0,0);
    static final LocalReferenceChainRisk UNKNOWN=new LocalReferenceChainRisk(-1,-1);
    final double metres,radians;
    LocalReferenceChainRisk(double metres,double radians){
        if(!valid(metres,radians))throw new IllegalArgumentException("Invalid chain risk");
        this.metres=metres;this.radians=radians;
    }
    static boolean valid(double metres,double radians){
        return (metres==-1&&radians==-1)
            ||(Double.isFinite(metres)&&Double.isFinite(radians)&&metres>=0&&radians>=0);
    }
    boolean known(){return metres>=0;}
    static LocalReferenceChainRisk worst(LocalReferenceChainRisk a,LocalReferenceChainRisk b){
        if(!a.known()||!b.known())return UNKNOWN;
        return new LocalReferenceChainRisk(Math.max(a.metres,b.metres),Math.max(a.radians,b.radians));
    }
    LocalReferenceChainRisk extend(double rms,double rotation,double lever){
        if(!known()||!Double.isFinite(rms)||!Double.isFinite(rotation)||!Double.isFinite(lever)
                ||rms<0||rotation<0||lever<0)return UNKNOWN;
        // A nonzero floor avoids pretending that perfect observed residuals
        // prove a perfect sensor. These heuristic floors require field calibration.
        double angle=radians+Math.max(rotation,Math.toRadians(0.02));
        double linear=metres+Math.max(rms,0.001)+angle*lever;
        return valid(linear,angle)?new LocalReferenceChainRisk(linear,angle):UNKNOWN;
    }
    // A verified alternative path must improve both components, never
    // manufacture an optimistic pair by mixing unrelated paths.
    boolean betterThan(LocalReferenceChainRisk old){
        return known()&&(!old.known()||
                (metres<=old.metres&&radians<=old.radians&&
                (metres<old.metres||radians<old.radians)));
    }
    boolean elevated(){return known()&&(metres>=0.10||radians>=Math.toRadians(1));}
    String warning(){
        if(!known())return "Kettenrisiko unbekannt";
        return elevated()?"Kettenrisiko erhöht · Kontrollmessung empfohlen":"";
    }
}
