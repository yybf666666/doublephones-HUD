package com.yeye.lanhud;

import java.util.concurrent.*;

/** Bounded compressed-video queue. A dropped frame requires a fresh keyframe before resuming. */
public final class FrameQueue {
    private final ArrayBlockingQueue<Wire.Packet> queue=new ArrayBlockingQueue<>(4);
    private boolean recovering;
    public synchronized boolean offer(Wire.Packet p,boolean keyframe) {
        if(recovering&&!keyframe)return false;
        if(!queue.offer(p)) { recovering=true;return false; }
        if(keyframe)recovering=false;
        return true;
    }
    public synchronized void beginReconfigure(){queue.clear();recovering=true;}
    public synchronized void reconfigure(Wire.Packet config) {
        if(config.kind!=Wire.CONFIG)throw new IllegalArgumentException("Expected codec config");
        queue.clear();recovering=true;queue.add(config);
    }
    public Wire.Packet poll(long millis) throws InterruptedException { return queue.poll(millis,TimeUnit.MILLISECONDS); }
    public int size(){return queue.size();}
}
