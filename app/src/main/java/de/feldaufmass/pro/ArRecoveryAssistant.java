package de.feldaufmass.pro;

/** Local recovery guidance; never approves a pose or changes geometry. */
final class ArRecoveryAssistant {
    static final long MANUAL_ADVICE_MS=12_000;
    enum Stage {
        IDLE(""),
        SEARCH("AR-Assistent: Automatische Suche · Manuell ausrichten jederzeit möglich"),
        MANUAL_RECOMMENDED("AR-Assistent: Manuell ausrichten empfohlen · automatische Suche läuft weiter"),
        NO_REFERENCE("AR-Assistent: Keine lokale Referenz · bekannte Trassenpunkte manuell zuordnen"),
        UNAVAILABLE("AR-Assistent: OpenCV nicht verfügbar · manuell ausrichten"),
        PAUSED("AR-Assistent: OpenCV pausiert · manuell ausrichten möglich"),
        TRACKING_WAIT("AR-Assistent: ARCore-Tracking abwarten · Entwurf bleibt gespeichert"),
        MANUAL_ACTIVE("");
        final String hint;
        Stage(String hint){this.hint=hint;}
    }
    /** One point is a provisional manual placement, never a marker solution. */
    static boolean canUseSingleControl(boolean marker,int references,int observations){
        return !marker&&references==1&&observations==1;
    }
    private int generation;
    private long started=-1;
    Stage assess(long now,int currentGeneration,boolean blocked,boolean manual,
                 boolean tracking,boolean unavailable,boolean paused,boolean missing){
        if(!blocked||manual){
            started=-1;
            return blocked?Stage.MANUAL_ACTIVE:Stage.IDLE;
        }
        if(started<0||generation!=currentGeneration||now<started){
            generation=currentGeneration;started=now;
        }
        if(!tracking)return Stage.TRACKING_WAIT;
        if(unavailable)return Stage.UNAVAILABLE;
        if(missing)return Stage.NO_REFERENCE;
        if(paused)return Stage.PAUSED;
        return now-started>=MANUAL_ADVICE_MS?Stage.MANUAL_RECOMMENDED:Stage.SEARCH;
    }
}
