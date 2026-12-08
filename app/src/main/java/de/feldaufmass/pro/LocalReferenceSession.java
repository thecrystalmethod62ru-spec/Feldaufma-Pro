package de.feldaufmass.pro;

import android.app.Activity;
import com.google.ar.core.Config;
import com.google.ar.core.Session;

/** Dedicated session factory for the isolated experiment.
 * Never share this session with the production ArSessionController.
 * The caller must pause the production session before opening this one,
 * and owns resume, pause and close on the experimental session. */
final class LocalReferenceSession {
    private LocalReferenceSession() {}

    static Session open(Activity activity) throws Exception {
        Session session=new Session(activity);
        boolean configured=false;
        try {
            Config config=session.getConfig();
            config.setCloudAnchorMode(Config.CloudAnchorMode.DISABLED);
            if(session.isDepthModeSupported(Config.DepthMode.AUTOMATIC))
                config.setDepthMode(Config.DepthMode.AUTOMATIC);
            session.configure(config);
            configured=true;
            return session;
        } finally {
            if(!configured) session.close();
        }
    }
}
