package de.feldaufmass.pro;

import android.graphics.Path;
import android.graphics.PathMeasure;
import java.util.List;

/** Intersection in project XY coordinates, expressed in square metres. */
final class AreaOverlap {
    private AreaOverlap() {}

    static double squareMetres(AreaMeasurement a, AreaMeasurement b) {
        if (!a.isValidBoundary() || !b.isValidBoundary()) return 0;
        List<AreaMeasurement.Point> points = a.getBoundary();
        double ox = points.get(0).x, oy = points.get(0).y;
        Path intersection = polygon(points, ox, oy);
        if (!intersection.op(polygon(b.getBoundary(), ox, oy), Path.Op.INTERSECT))
            throw new IllegalStateException("Polygon intersection failed");
        PathMeasure measure = new PathMeasure(intersection, true);
        double total = 0;
        do {
            float length = measure.getLength();
            if (!(length > 0)) continue;
            // Path.op on straight polygon edges produces straight contours.
            // Approximate their signed area by sampling at <= 1 cm intervals.
            int steps = Math.max(3, (int)Math.ceil(length / 0.01));
            if (steps > 2000000) throw new IllegalArgumentException("Contour too large");
            float[] first = new float[2], prev = new float[2], next = new float[2];
            if (!measure.getPosTan(0, first, null)) continue;
            prev[0] = first[0]; prev[1] = first[1];
            for (int i = 1; i < steps; i++) {
                if (!measure.getPosTan((float)((double)length * i / steps), next, null)) continue;
                total += (double)prev[0]*next[1] - (double)next[0]*prev[1];
                prev[0] = next[0]; prev[1] = next[1];
            }
            total += (double)prev[0]*first[1] - (double)first[0]*prev[1];
        } while (measure.nextContour());
        return Math.abs(total) * 0.5;
    }

    private static Path polygon(List<AreaMeasurement.Point> points, double ox, double oy) {
        Path path = new Path();
        boolean first = true;
        for (AreaMeasurement.Point p : points) {
            float x = (float)(p.x - ox), y = (float)(p.y - oy);
            if (first) { path.moveTo(x, y); first = false; }
            else path.lineTo(x, y);
        }
        path.close();
        return path;
    }
}
