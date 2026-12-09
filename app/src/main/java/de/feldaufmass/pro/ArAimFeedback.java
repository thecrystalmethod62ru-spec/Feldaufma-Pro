package de.feldaufmass.pro;

/** Advisory haptic edge detector. No influence on hit tests or saved geometry. */
final class ArAimFeedback {
    private static final long READY_NS=180_000_000L;
    private static final long REARM_NS=350_000_000L;
    private static final long COOLDOWN_NS=1_200_000_000L;
    private long readySince=-1,lostSince=-1,lastPulse=-1,lastFrame=-1;
    private boolean armed=true;
    void reset(){readySince=-1;lostSince=-1;lastFrame=-1;armed=true;}
    boolean update(long time,boolean eligible,boolean ready){
        if(!eligible||time<=0){reset();return false;}
        if(time==lastFrame)return false;
        // A camera restart can rewind its timestamp; a long stall cannot
        // count towards the continuous readiness period either.
        if((lastFrame>=0&&time<lastFrame)||(lastPulse>=0&&time<lastPulse)){
            reset();lastPulse=-1;
        }else if(lastFrame>=0&&time-lastFrame>=250_000_000L){
            readySince=-1;lostSince=-1;
        }
        lastFrame=time;
        if(!ready){
            readySince=-1;
            if(lostSince<0)lostSince=time;
            if(time-lostSince>=REARM_NS)armed=true;
            return false;
        }
        lostSince=-1;
        if(readySince<0)readySince=time;
        if(!armed||time-readySince<READY_NS||(lastPulse>=0&&time-lastPulse<COOLDOWN_NS))return false;
        lastPulse=time;armed=false;return true;
    }
}
