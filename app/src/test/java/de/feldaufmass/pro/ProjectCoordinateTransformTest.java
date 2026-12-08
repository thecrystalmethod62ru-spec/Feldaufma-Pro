package de.feldaufmass.pro;

import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectCoordinateTransformTest {
    private static final double EPS = 1e-8;

    @Test public void rotatesAndTranslatesMetricCoordinates() {
        ProjectCoordinateTransform t = ProjectCoordinateTransform.fromControls(
            2, 3, 7, 3, 100, 200, 100, 205, .01);
        assertArrayEquals(new double[]{100, 200}, t.toProject(2, 3), EPS);
        assertArrayEquals(new double[]{100, 205}, t.toProject(7, 3), EPS);
        assertArrayEquals(new double[]{98, 203}, t.toProject(5, 5), EPS);
        assertEquals(0, t.controlResidualMetres, EPS);
    }

    @Test public void inverseRoundTripAndDistancesArePreserved() {
        ProjectCoordinateTransform t = ProjectCoordinateTransform.fromControls(
            -4, 6, -1, 10, 1000, 2000, 1004, 1997, .001);
        double[] a = t.toProject(-10, -5);
        double[] b = t.toProject(8, 12);
        assertArrayEquals(new double[]{-10, -5}, t.toLocal(a[0], a[1]), EPS);
        assertEquals(Math.hypot(18, 17), Math.hypot(b[0]-a[0], b[1]-a[1]), EPS);
    }

    @Test public void acceptedResidualDoesNotScaleDrawing() {
        ProjectCoordinateTransform t = ProjectCoordinateTransform.fromControls(
            0, 0, 10, 0, 50, 60, 60.02, 60, .03);
        assertEquals(.02, t.controlResidualMetres, EPS);
        assertArrayEquals(new double[]{60, 60}, t.toProject(10, 0), EPS);
    }

    @Test(expected=IllegalArgumentException.class)
    public void inconsistentControlDistanceRejected() {
        ProjectCoordinateTransform.fromControls(0,0,10,0,0,0,11,0,.05);
    }

    @Test(expected=IllegalArgumentException.class)
    public void coincidentControlPointsRejected() {
        ProjectCoordinateTransform.fromControls(0,0,0,0,5,5,6,5,.05);
    }

    @Test(expected=IllegalArgumentException.class)
    public void nonFiniteInputRejected() {
        ProjectCoordinateTransform.fromControls(0,0,Double.NaN,0,5,5,6,5,.05);
    }

    @Test(expected=IllegalArgumentException.class)
    public void negativeToleranceRejected() {
        ProjectCoordinateTransform.fromControls(0,0,1,0,5,5,6,5,-.01);
    }
}
