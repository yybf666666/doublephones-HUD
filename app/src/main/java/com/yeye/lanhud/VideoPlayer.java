package com.yeye.lanhud;

import android.os.SystemClock;
import android.view.Surface;

/** Bounded playback recovery never closes the network reader or its authenticated session. */
final class VideoPlayer implements AutoCloseable {
    interface Listener {void rendered(long token);void recovering();}
    private final VideoInbox inbox=new VideoInbox();private final Surface surface;private final Listener listener;
    private volatile boolean running=true;private Thread worker;
    VideoPlayer(Surface s,Listener l){surface=s;listener=l;worker=new Thread(this::play,"HUD-playback");worker.start();}
    boolean configure(Wire.Packet c){return inbox.configure(c);}
    void offer(Wire.Packet p){inbox.offer(p);}
    private void play(){VideoDecoder decoder=null;Wire.Packet current=null;VideoInbox.Item pending=null;boolean needsKey=true;long queuedAt=0;
        try{while(running){
            try{
                if(decoder!=null)decoder.drain();
                if(pending==null){pending=inbox.poll(5);queuedAt=SystemClock.elapsedRealtime();}
                if(pending==null)continue;
                boolean key=(pending.frame.flags&1)!=0;
                if(needsKey&&!key){pending=null;continue;}
                if(System.nanoTime()-pending.receivedNanos>750_000_000L){pending=null;inbox.recover();needsKey=true;listener.recovering();continue;}
                if(decoder==null||!VideoInbox.sameConfig(current,pending.config)){
                    if(!key){pending=null;needsKey=true;continue;}
                    if(decoder!=null)decoder.close();current=pending.config;
                    decoder=new VideoDecoder(current,surface,token->{if(running)listener.rendered(token);});needsKey=false;
                }
                if(decoder.feed(pending.frame)){needsKey=false;pending=null;}
                else if(SystemClock.elapsedRealtime()-queuedAt>500){throw new IllegalStateException("Decoder input stalled");}
                else Thread.sleep(2);
            }catch(Exception e){
                if(!running)break;
                android.util.Log.w("LanHUD","Recovering decoder without disconnecting",e);
                if(decoder!=null){decoder.close();decoder=null;}current=null;pending=null;needsKey=true;inbox.recover();listener.recovering();
                Thread.sleep(100);
            }
        }}catch(InterruptedException e){Thread.currentThread().interrupt();}
        finally{if(decoder!=null)decoder.close();}
    }
    @Override public void close(){running=false;if(worker!=null){worker.interrupt();try{worker.join(2000);}catch(InterruptedException e){Thread.currentThread().interrupt();}}}
}
