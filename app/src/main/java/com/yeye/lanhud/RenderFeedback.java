package com.yeye.lanhud;

import java.util.concurrent.*;

/** Return only actual presentation confirmations; never block the Android UI callback. */
final class RenderFeedback implements AutoCloseable {
    private final Wire.Session channel;private final ArrayBlockingQueue<Long> pending=new ArrayBlockingQueue<>(1);
    private volatile boolean running=true;private long lastOffered;private final Thread worker;
    RenderFeedback(Wire.Session c){channel=c;worker=new Thread(this::loop,"HUD-render-feedback");worker.start();}
    void offer(long token){long now=System.nanoTime();if(token<=0||now-lastOffered<150_000_000L)return;lastOffered=now;pending.clear();pending.offer(token);}
    private void loop(){try{while(running){Long token=pending.poll(500,TimeUnit.MILLISECONDS);if(token!=null)channel.write(Wire.Packet.renderAck(token));}}
        catch(Exception error){if(running)try{channel.close();}catch(java.io.IOException ignored){}}}
    @Override public void close(){running=false;worker.interrupt();}
}
