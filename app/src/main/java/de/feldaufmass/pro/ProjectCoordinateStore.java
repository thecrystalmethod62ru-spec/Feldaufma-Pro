package de.feldaufmass.pro;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;

/** Use only the owning project's preferences. Missing registration is not identity. */
final class ProjectCoordinateStore {
    static final String KEY = "projectCoordinateRegistration";
    private final SharedPreferences preferences;

    ProjectCoordinateStore(SharedPreferences preferences) {
        this.preferences = java.util.Objects.requireNonNull(preferences);
    }

    ProjectCoordinateTransform load() throws JSONException {
        if (!preferences.contains(KEY)) return null;
        try {
            JSONArray array = new JSONArray(preferences.getString(KEY, ""));
            if (array.length() != 8) throw new JSONException("Ungültige Koordinatenregistrierung");
            double[] values = new double[array.length()];
            for (int i = 0; i < values.length; i++) values[i] = array.getDouble(i);
            return ProjectCoordinateTransform.restore(values);
        } catch (IllegalArgumentException | ClassCastException ex) {
            throw new JSONException("Ungültige Koordinatenregistrierung: " + ex.getMessage());
        }
    }

    boolean save(ProjectCoordinateTransform transform) throws JSONException {
        JSONArray array = new JSONArray();
        for (double value : transform.snapshot()) array.put(value);
        return preferences.edit().putString(KEY, array.toString()).commit();
    }

    boolean clear() {
        return preferences.edit().remove(KEY).commit();
    }
}
