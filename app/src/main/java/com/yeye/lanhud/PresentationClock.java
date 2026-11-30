package com.yeye.lanhud;

/** Normalize duplicate/reset encoder PTS; never compare unrelated device clocks to end a session. */
public final class PresentationClock {
    private boolean started;private long lastSource,out;
    public long next(long source){
        if(!started){started=true;lastSource=source;return 0;}
        long delta=source-lastSource;lastSource=source;
        out+=delta<=0?33333:Math.min(delta,200000);return out;
    }
}
