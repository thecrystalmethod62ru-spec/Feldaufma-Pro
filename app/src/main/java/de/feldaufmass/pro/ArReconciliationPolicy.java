package de.feldaufmass.pro;

/** Read-only reconciliation policy. Passing is a recommendation, not permission
 * to modify a draft or merge maps. Unknown point provenance always fails closed. */
final class ArReconciliationPolicy {
    enum Decision {
        NO_BASELINE("Originalbestand unbekannt – getrennt lassen"),
        NO_VALID_EVIDENCE("Referenzlage nicht ausreichend bestätigt – getrennt lassen"),
        EDIT_CONFLICT("Bestand geändert – manuelle Prüfung erforderlich"),
        SEAM_CONFLICT("Übergang außerhalb Toleranz – manuelle Prüfung erforderlich"),
        POSITION_CONFLICT("Neupunkte außerhalb Toleranz – manuelle Prüfung erforderlich"),
        NO_NEW_POINTS("Keine neuen Messpunkte – Referenzwechsel prüfbar"),
        REVIEW_POSSIBLE("Kleine Abweichung – Zusammenführung prüfbar");
        final String label;
        Decision(String label){this.label=label;}
    }
    static double tolerance(double routeMetres){return tolerance(routeMetres,ArAccuracyProfile.ACTIVE);}
    static double tolerance(double routeMetres,ArAccuracyProfile accuracy){
        if(!Double.isFinite(routeMetres)||routeMetres<0)return Double.NaN;
        // Conservative initial policy, not a measured accuracy guarantee.
        // 1 cm through 2 m, 2 cm at 5 m, 3 cm at 10 m, 4 cm at 20 m, 5 cm at 30 m.
        double[] x={2,5,10,20,30},y={.01,.02,.03,.04,.05};
        if(routeMetres<=x[0])return Math.min(y[0],accuracy.maxMetres);
        for(int i=1;i<x.length;i++)if(routeMetres<=x[i])
            return Math.min(accuracy.maxMetres,y[i-1]+(y[i]-y[i-1])*(routeMetres-x[i-1])/(x[i]-x[i-1]));
        return Math.min(accuracy.maxMetres,y[y.length-1]);
    }
    static Decision assess(ArReconciliationPreview.Result p,double routeMetres,double spreadMetres,double poseDifferenceMetres){
        if(p==null)return Decision.NO_BASELINE;
        double limit=tolerance(routeMetres);
        if(!Double.isFinite(limit)||!valid(spreadMetres)||!valid(poseDifferenceMetres)
                ||!valid(p.maxNewShift)||!valid(p.maxSeamLengthChange)||spreadMetres>limit)
            return Decision.NO_VALID_EVIDENCE;
        if(p.edited>0||p.removed>0||p.ambiguousSeams>0)return Decision.EDIT_CONFLICT;
        // Reserve uncertainty margin for the measured variation of the relation.
        // This is a conservative screening rule, not a statistical confidence interval.
        if(p.maxSeamLengthChange+spreadMetres>limit)return Decision.SEAM_CONFLICT;
        if(p.maxNewShift+spreadMetres>limit||poseDifferenceMetres+spreadMetres>limit)
            return Decision.POSITION_CONFLICT;
        return p.added==0?Decision.NO_NEW_POINTS:Decision.REVIEW_POSSIBLE;
    }
    private static boolean valid(double v){return Double.isFinite(v)&&v>=0;}
}
