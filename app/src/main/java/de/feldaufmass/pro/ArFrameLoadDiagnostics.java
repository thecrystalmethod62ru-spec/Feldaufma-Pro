package de.feldaufmass.pro;

/** Session-only observations of coincident load, not a causal profiler. */
final class ArFrameLoadDiagnostics {
    static final int HEAT=1, HEAP=2, SAVER=4, SEARCH=8, CAPTURE=16, CHECK=32;
    private static final String[] LABELS={"Thermik","Speicherdruck","Energiesparmodus",
            "Positionssuche aktiv","Referenzerfassung aktiv","Kontrollsuche aktiv"};
    private final long[] coincident=new long[LABELS.length];
    private long last=-1,slowWindows,unexplained,episodes;
    private int consecutive;
    synchronized void observe(long now,double fps,int factors){
        if(now<0||now<=last||!Double.isFinite(fps)||fps<0)return;
        if(last>=0&&now-last>5000)consecutive=0;
        last=now;
        if(fps>=24){consecutive=0;return;}
        slowWindows++;
        if(++consecutive==2)episodes++;
        int known=factors&63;
        if(known==0)unexplained++;
        for(int i=0;i<coincident.length;i++)if((known&(1<<i))!=0)coincident[i]++;
    }
    synchronized void resetSequence(){last=-1;consecutive=0;}
    synchronized String report(){
        StringBuilder s=new StringBuilder("Diagnostic AI · FPS unter 24: ").append(slowWindows)
                .append(" Messfenster · ").append(episodes).append(" anhaltende Einbrüche");
        for(int i=0;i<coincident.length;i++)if(coincident[i]>0)
            s.append(" · ").append(LABELS[i]).append(": ").append(coincident[i]);
        return s.append(" · ohne erfassten Begleitfaktor: ").append(unexplained)
                .append(" (zeitgleich beobachtet, kein Ursachennachweis)").toString();
    }
}
