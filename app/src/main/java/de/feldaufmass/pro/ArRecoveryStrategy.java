package de.feldaufmass.pro;

/** Classifies observed solver failures, not physical causes or absolute accuracy. */
final class ArRecoveryStrategy {
    enum Cause { TOO_FEW_FEATURES, TOO_FEW_MATCHES, CLUSTERED, GEOMETRY_REJECTED, INVALID_INPUT, UNKNOWN }
    private ArRecoveryStrategy(){}
    static Cause classify(int features,String diagnostic){
        if(features<12)return Cause.TOO_FEW_FEATURES;
        if(diagnostic==null)return Cause.UNKNOWN;
        if(diagnostic.startsWith("ORB Treffer"))return Cause.TOO_FEW_MATCHES;
        if(diagnostic.startsWith("Merkmale zu eng"))return Cause.CLUSTERED;
        if(diagnostic.startsWith("PnP")||diagnostic.startsWith("RANSAC")||diagnostic.startsWith("Projektionsfehler")
                ||diagnostic.startsWith("Ungültige Tiefe")||diagnostic.startsWith("Ungültige Pose"))return Cause.GEOMETRY_REJECTED;
        if(diagnostic.startsWith("Ungültige"))return Cause.INVALID_INPUT;
        return Cause.UNKNOWN;
    }
    // A weakly supported match may still enter the unchanged confirmation
    // gate. It must not narrow the next search to its own neighbourhood.
    // Missing or moved landmarks never remove global descriptor competitors.
    static boolean retainLocalSearch(int inliers,int stable){
        return inliers>=12&&stable>=8&&stable<=inliers&&2L*stable>=inliers;
    }
    // A dense cluster of historically linked points on one object is
    // weaker evidence for narrowing search than distributed support.
    // The full-map solver and metric confirmation gates are unaffected.
    static boolean retainLocalSearch(int inliers,int stable,int stableCells){
        return retainLocalSearch(inliers,stable)&&stableCells>=4&&stableCells<=stable;
    }
    static boolean expandLocal(Cause cause){
        return cause==Cause.TOO_FEW_MATCHES||cause==Cause.UNKNOWN;
    }
    static boolean photoAdvisory(Cause cause,String imageHint){
        // Appearance cannot resolve a rejected geometric solution. Only
        // attempt an advisory local bridge for insufficient global matches.
        return cause==Cause.TOO_FEW_MATCHES&&(imageHint==null||imageHint.isEmpty());
    }
}
