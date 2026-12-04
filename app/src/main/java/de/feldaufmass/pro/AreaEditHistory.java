package de.feldaufmass.pro;

import java.util.ArrayDeque;
import org.json.JSONException;
import org.json.JSONObject;

/** History for one area editor. Capture before an accepted edit; restore by replacing the area with the returned snapshot. */
public final class AreaEditHistory {
    private static final int LIMIT = 50;
    private final ArrayDeque<String> undo = new ArrayDeque<>();
    private final ArrayDeque<String> redo = new ArrayDeque<>();
    private final String areaId;

    public AreaEditHistory(AreaMeasurement initial) { areaId = initial.id; }

    private String snapshot(AreaMeasurement area) throws JSONException {
        if (!areaId.equals(area.id)) throw new IllegalArgumentException("Falsche Fläche");
        return area.toJson().toString();
    }

    private static void push(ArrayDeque<String> stack, String value) {
        stack.addLast(value);
        if (stack.size() > LIMIT) stack.removeFirst();
    }

    public void recordEdit(AreaMeasurement before, AreaMeasurement after) throws JSONException {
        String previous = snapshot(before), next = snapshot(after);
        if (previous.equals(next)) return;
        push(undo, previous);
        redo.clear();
    }

    public boolean canUndo() { return !undo.isEmpty(); }
    public boolean canRedo() { return !redo.isEmpty(); }

    public AreaMeasurement undo(AreaMeasurement current) throws JSONException {
        return restore(current, undo, redo);
    }

    public AreaMeasurement redo(AreaMeasurement current) throws JSONException {
        return restore(current, redo, undo);
    }

    private AreaMeasurement restore(AreaMeasurement current, ArrayDeque<String> source,
                                    ArrayDeque<String> destination) throws JSONException {
        String now = snapshot(current);
        if (source.isEmpty()) return current;
        AreaMeasurement restored = AreaMeasurement.fromJson(new JSONObject(source.peekLast()));
        if (!areaId.equals(restored.id)) throw new JSONException("Falsche Flächen-ID");
        push(destination, now);
        source.removeLast();
        return restored;
    }

    public static AreaMeasurement copy(AreaMeasurement area) throws JSONException {
        return AreaMeasurement.fromJson(area.toJson());
    }
}
