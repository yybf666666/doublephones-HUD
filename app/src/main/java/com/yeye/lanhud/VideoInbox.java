package com.yeye.lanhud;

import java.util.Arrays;
import java.util.concurrent.*;

/** Socket reader never waits for a decoder. Each frame carries its exact codec configuration. */
public final class VideoInbox {
    public static final class Item {
        public final Wire.Packet config,frame;public final long receivedNanos;
        Item(Wire.Packet c,Wire.Packet f){config=c;frame=f;receivedNanos=System.nanoTime();}
    }
    private final ArrayBlockingQueue<Item> frames=new ArrayBlockingQueue<>(4);
    private Wire.Packet config;private boolean needsKey=true;
    public static boolean sameConfig(Wire.Packet a,Wire.Packet b){return a!=null&&b!=null&&a.width==b.width&&a.height==b.height&&Arrays.equals(a.data,b.data)&&Arrays.equals(a.extra,b.extra);}
    public synchronized boolean configure(Wire.Packet packet){
        if(packet.kind!=Wire.CONFIG)throw new IllegalArgumentException("Expected config");
        if(sameConfig(config,packet))return false;config=packet;recover();return true;
    }
    public synchronized boolean offer(Wire.Packet frame){
        if(frame.kind!=Wire.FRAME||config==null)return false;
        boolean key=(frame.flags&1)!=0;
        if(needsKey&&!key)return false;
        if(frames.remainingCapacity()==0){recover();if(!key)return false;}
        if(!frames.offer(new Item(config,frame)))return false;
        needsKey=false;return true;
    }
    public synchronized void recover(){frames.clear();needsKey=true;}
    public Item poll(long millis)throws InterruptedException{return frames.poll(millis,TimeUnit.MILLISECONDS);}
    public int size(){return frames.size();}
}
