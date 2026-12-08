package de.feldaufmass.pro;

/** Rigid metric registration from a local drawing to project XY.
 * Source coordinates must already be in metres, with Y pointing up.
 * Two corresponding control points define translation and rotation.
 */
final class ProjectCoordinateTransform {
    private final double sx, sy, tx, ty, cos, sin;
    final double controlResidualMetres;

    private ProjectCoordinateTransform(double sx,double sy,double tx,double ty,
                                       double cos,double sin,double residual) {
        this.sx=sx; this.sy=sy; this.tx=tx; this.ty=ty;
        this.cos=cos; this.sin=sin; this.controlResidualMetres=residual;
    }

    static ProjectCoordinateTransform fromControls(double sx,double sy,double sx2,double sy2,
            double tx,double ty,double tx2,double ty2,double toleranceMetres) {
        for(double v:new double[]{sx,sy,sx2,sy2,tx,ty,tx2,ty2,toleranceMetres})
            if(!Double.isFinite(v)) throw new IllegalArgumentException("Ungültige Koordinaten");
        double a=sx2-sx,b=sy2-sy,c=tx2-tx,d=ty2-ty;
        double source=Math.hypot(a,b),target=Math.hypot(c,d);
        if(!Double.isFinite(source)||!Double.isFinite(target)||source<0.01||target<0.01||toleranceMetres<0)
            throw new IllegalArgumentException("Referenzpunkte prüfen");
        double residual=Math.abs(source-target);
        if(residual>toleranceMetres)
            throw new IllegalArgumentException("Referenzabstände stimmen nicht überein");
        double angle=Math.atan2(d,c)-Math.atan2(b,a);
        return new ProjectCoordinateTransform(sx,sy,tx,ty,Math.cos(angle),Math.sin(angle),residual);
    }

    /** Versioned metric registration snapshot for project persistence. */
    double[] snapshot() {
        return new double[]{1,sx,sy,tx,ty,cos,sin,controlResidualMetres};
    }

    static ProjectCoordinateTransform restore(double[] values) {
        if(values==null||values.length!=8||values[0]!=1)
            throw new IllegalArgumentException("Unbekannte Koordinatenregistrierung");
        for(double v:values)
            if(!Double.isFinite(v)) throw new IllegalArgumentException("Ungültige Koordinatenregistrierung");
        double norm=Math.hypot(values[5],values[6]);
        if(Math.abs(norm-1)>1e-9||values[7]<0)
            throw new IllegalArgumentException("Ungültige Koordinatenregistrierung");
        return new ProjectCoordinateTransform(values[1],values[2],values[3],values[4],
                values[5]/norm,values[6]/norm,values[7]);
    }

    double[] toProject(double x,double y) {
        double a=x-sx,b=y-sy;
        return new double[]{tx+cos*a-sin*b,ty+sin*a+cos*b};
    }

    double[] toLocal(double x,double y) {
        double a=x-tx,b=y-ty;
        return new double[]{sx+cos*a+sin*b,sy-sin*a+cos*b};
    }
}
