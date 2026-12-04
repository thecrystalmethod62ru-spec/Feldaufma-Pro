package de.feldaufmass.pro;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** Project-local planar area, coordinates and thicknesses in metres. */
public final class AreaMeasurement {
    public final String id;
    public AreaMeasurement() { this(UUID.randomUUID().toString()); }
    private AreaMeasurement(String id) { this.id = id; }
    public String name = "Fläche";
    private double excavationDepth;
    private final List<Point> boundary = new ArrayList<>();
    private final List<Layer> layers = new ArrayList<>();

    public static final class Point {
        public final double x, y;
        public Point(double x, double y) {
            if (!Double.isFinite(x) || !Double.isFinite(y))
                throw new IllegalArgumentException("Ungültige Koordinaten");
            this.x = x; this.y = y;
        }
    }

    public static final class Layer {
        public final String material;
        public final double thickness;
        public Layer(String material, double thickness) {
            if (material == null || material.trim().isEmpty())
                throw new IllegalArgumentException("Material fehlt");
            this.material = material;
            this.thickness = nonnegative(thickness);
        }
    }

    private static double nonnegative(double value) {
        if (!Double.isFinite(value) || value < 0)
            throw new IllegalArgumentException("Ungültiges Maß");
        return value;
    }

    public void setExcavationDepth(double depth) { excavationDepth = nonnegative(depth); }
    public double getExcavationDepth() { return excavationDepth; }
    public void addPoint(double x, double y) { boundary.add(new Point(x, y)); }
    public void addLayer(String material, double thickness) { layers.add(new Layer(material, thickness)); }
    public void setPoint(int index, double x, double y) { boundary.set(index, new Point(x, y)); }
    public void insertPoint(int index, double x, double y) { boundary.add(index, new Point(x, y)); }
    public void removePoint(int index) { boundary.remove(index); }
    public void setLayer(int index, String material, double thickness) {
        layers.set(index, new Layer(material, thickness));
    }
    public void removeLayer(int index) { layers.remove(index); }
    public void moveLayer(int from, int to) {
        if (from < 0 || from >= layers.size() || to < 0 || to >= layers.size())
            throw new IndexOutOfBoundsException("Ungültige Schicht");
        if (from != to) layers.add(to, layers.remove(from));
    }
    public List<Point> getBoundary() { return Collections.unmodifiableList(boundary); }
    public List<Layer> getLayers() { return Collections.unmodifiableList(layers); }

    private static double cross(Point a, Point b, Point c) {
        return (b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x);
    }
    private static boolean onSegment(Point a, Point b, Point p) {
        return Math.abs(cross(a,b,p)) <= 1e-9
            && p.x >= Math.min(a.x,b.x)-1e-9 && p.x <= Math.max(a.x,b.x)+1e-9
            && p.y >= Math.min(a.y,b.y)-1e-9 && p.y <= Math.max(a.y,b.y)+1e-9;
    }
    private static boolean intersects(Point a, Point b, Point c, Point d) {
        double u=cross(a,b,c), v=cross(a,b,d), w=cross(c,d,a), z=cross(c,d,b);
        return (((u>0 && v<0)||(u<0 && v>0)) && ((w>0 && z<0)||(w<0 && z>0)))
            || onSegment(a,b,c) || onSegment(a,b,d) || onSegment(c,d,a) || onSegment(c,d,b);
    }
    public boolean isValidBoundary() {
        int n=boundary.size();
        if (n<3) return false;
        for (int i=0;i<n;i++) {
            Point a=boundary.get(i), b=boundary.get((i+1)%n);
            if (Math.hypot(a.x-b.x,a.y-b.y)<0.001) return false;
            for (int j=i+1;j<n;j++) {
                if (j==i+1 || (i==0 && j==n-1)) continue;
                if (intersects(a,b,boundary.get(j),boundary.get((j+1)%n))) return false;
            }
        }
        double value=rawArea();
        return Double.isFinite(value) && value>=0.000001;
    }

    /** Horizontal area of a simple, non-self-intersecting closed polygon. */
    public double area() { return isValidBoundary() ? rawArea() : 0; }

    private double rawArea() {
        if (boundary.size() < 3) return 0;
        double sum = 0;
        Point origin = boundary.get(0);
        for (int i = 0; i < boundary.size(); i++) {
            Point a = boundary.get(i), b = boundary.get((i + 1) % boundary.size());
            sum += (a.x-origin.x)*(b.y-origin.y)-(b.x-origin.x)*(a.y-origin.y);
        }
        return Math.abs(sum) / 2;
    }

    public double perimeter() {
        if (!isValidBoundary()) return 0;
        double sum = 0;
        for (int i = 0; i < boundary.size(); i++) {
            Point a = boundary.get(i), b = boundary.get((i + 1) % boundary.size());
            sum += Math.hypot(a.x-b.x, a.y-b.y);
        }
        return sum;
    }

    public org.json.JSONObject toJson() throws org.json.JSONException {
        org.json.JSONObject out = new org.json.JSONObject();
        out.put("id", id).put("name", name).put("depth", excavationDepth);
        org.json.JSONArray points = new org.json.JSONArray();
        for (Point p : boundary) points.put(new org.json.JSONArray().put(p.x).put(p.y));
        org.json.JSONArray materials = new org.json.JSONArray();
        for (Layer l : layers) materials.put(new org.json.JSONObject().put("material", l.material).put("thickness", l.thickness));
        return out.put("boundary", points).put("layers", materials);
    }

    public static AreaMeasurement fromJson(org.json.JSONObject in) throws org.json.JSONException {
        AreaMeasurement area = new AreaMeasurement(in.getString("id"));
        area.name = in.getString("name");
        area.setExcavationDepth(in.getDouble("depth"));
        org.json.JSONArray points = in.getJSONArray("boundary");
        for (int i = 0; i < points.length(); i++) {
            org.json.JSONArray p = points.getJSONArray(i);
            area.addPoint(p.getDouble(0), p.getDouble(1));
        }
        org.json.JSONArray materials = in.getJSONArray("layers");
        for (int i = 0; i < materials.length(); i++) {
            org.json.JSONObject l = materials.getJSONObject(i);
            area.addLayer(l.getString("material"), l.getDouble("thickness"));
        }
        return area;
    }

    public double excavationVolume() { return area() * excavationDepth; }
    public double layerVolume(int index) { return area() * layers.get(index).thickness; }
    public double totalThickness() {
        double sum = 0;
        for (Layer layer : layers) sum += layer.thickness;
        return sum;
    }
}
