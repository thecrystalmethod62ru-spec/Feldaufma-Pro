package de.feldaufmass.pro;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Pass the existing project-specific preferences, never global preferences. */
public final class AreaMeasurementStore {
    public static final String KEY = "areaMeasurements";
    private final SharedPreferences preferences;

    public AreaMeasurementStore(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    public List<AreaMeasurement> load() throws JSONException {
        JSONArray array = new JSONArray(preferences.getString(KEY, "[]"));
        List<AreaMeasurement> result = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < array.length(); i++) {
            AreaMeasurement area = AreaMeasurement.fromJson(array.getJSONObject(i));
            if (!ids.add(area.id)) throw new JSONException("Doppelte Flächen-ID");
            result.add(area);
        }
        return result;
    }

    public boolean save(List<AreaMeasurement> areas) throws JSONException {
        return save(areas, null);
    }

    /** Save geometry and an explicitly supplied registration in one editor transaction.
     * A null registration preserves the existing project registration.
     */
    boolean save(List<AreaMeasurement> areas, ProjectCoordinateTransform registration) throws JSONException {
        JSONArray array = new JSONArray();
        Set<String> ids = new HashSet<>();
        for (AreaMeasurement area : areas) {
            if (!ids.add(area.id)) throw new JSONException("Doppelte Flächen-ID");
            array.put(area.toJson());
        }
        SharedPreferences.Editor editor = preferences.edit().putString(KEY, array.toString());
        if (registration != null) {
            JSONArray snapshot = new JSONArray();
            for (double value : registration.snapshot()) snapshot.put(value);
            editor.putString(ProjectCoordinateStore.KEY, snapshot.toString());
        }
        return editor.commit();
    }
}
