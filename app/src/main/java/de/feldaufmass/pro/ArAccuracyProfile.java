package de.feldaufmass.pro;

/** Metric agreement policy, not a guarantee of absolute survey accuracy.
 * One immutable profile per build; do not change during a recovery sequence.
 * Promote PRECISION_3_CM only after field validation and regression tests.
 * Sensor noise, rendering near planes, overlap and warning thresholds are
 * intentionally independent of the working tolerance. */
enum ArAccuracyProfile {
    WORKING_5_CM(5), PRECISION_3_CM(3);
    static final ArAccuracyProfile ACTIVE=WORKING_5_CM;
    final int centimetres;
    final double maxMetres;
    ArAccuracyProfile(int centimetres){
        this.centimetres=centimetres;maxMetres=centimetres/100.0;
    }
    boolean acceptsMetres(double metres){return Double.isFinite(metres)&&metres>=0&&metres<=maxMetres;}
    boolean acceptsSquared(double squared){
        return Double.isFinite(squared)&&squared>=0&&squared<=maxMetres*maxMetres;
    }
    double precisionSquared(){double half=maxMetres/2;return half*half;}
}
