package com.yeye.lanhud;

import java.util.*;

/** Bounded sender-owned timestamps. No comparison between sender and receiver clocks. */
public final class AckTracker {
    private final LinkedHashMap<Long,Boolean> pending=new LinkedHashMap<>();private long lastSent;
    public synchronized void clear(){pending.clear();lastSent=0;}
    public synchronized void sent(long token,long now){if(token<=0)return;pending.put(token,Boolean.TRUE);lastSent=now;while(pending.size()>128)pending.remove(pending.keySet().iterator().next());}
    public synchronized long acknowledge(long token,long now){
        if(!pending.containsKey(token)||token>now)return -1;
        Iterator<Long> i=pending.keySet().iterator();while(i.hasNext()){long t=i.next();if(t<=token)i.remove();}
        return (now-token)/1_000_000L;
    }
    public synchronized long waitingMillis(long now){if(pending.isEmpty()||now-lastSent>500_000_000L)return -1;return (now-pending.keySet().iterator().next())/1_000_000L;}
    public synchronized int size(){return pending.size();}
}
