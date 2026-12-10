package de.feldaufmass.pro;

import org.junit.Test;
import java.io.IOException;
import static org.junit.Assert.*;

public class ProjectBackupProfileTest {
    @Test public void acceptsStoredProfileDimensions() throws Exception {
        assertEquals(0.4f, MainActivity.validateProjectProfileFloat("baseProfileWidth", 0.4d), 0.00001f);
        assertEquals(1.2f, MainActivity.validateProjectProfileFloat("baseProfileDepth", 1.2d), 0.00001f);
        assertEquals(60f, MainActivity.validateProjectProfileFloat("baseSlopeAngle", 60), 0f);
        assertEquals(45f, MainActivity.validateProjectProfileFloat("baseSlopeAngle", 45), 0f);
        assertEquals(90f, MainActivity.validateProjectProfileFloat("baseSlopeAngle", 90), 0f);
    }

    @Test public void rejectsInvalidProfileDimensions() throws Exception {
        for (Object bad : new Object[]{null, "1.2", 0, -1, Double.NaN, Double.POSITIVE_INFINITY, Double.MAX_VALUE, Double.MIN_VALUE}) {
            reject("baseProfileWidth", bad);
            reject("baseProfileDepth", bad);
        }
        reject("baseSlopeAngle", 44.9d);
        reject("baseSlopeAngle", 90.1d);
        reject("unknown", 1);
    }

    private static void reject(String key, Object value) throws Exception {
        try {
            MainActivity.validateProjectProfileFloat(key, value);
            fail("Accepted invalid value: " + key + " " + value);
        } catch (IOException expected) {
            // Invalid archive fields must never become project preferences.
        }
    }
}
