package com.yeye.lanhud;

/** Video cadence and authenticated capture liveness are separate signals. Times are receiver-local. */
public final class ReceiveHealth {
    public enum Mode { WAITING, LIVE, HOLDING, RECOVERING, DISCONNECTED, CAPTURE_STALLED }
    private boolean connected,captureActive,recovering,hasImage;
    private long heartbeat=-1,lastVideo=-1,lastRendered=-1,awaitingRenderSince=-1;
    public synchronized void connected(long now){connected=true;captureActive=false;recovering=false;heartbeat=now;lastVideo=-1;lastRendered=-1;awaitingRenderSince=-1;}
    public synchronized void heartbeat(boolean active,long now){heartbeat=now;captureActive=active;}
    public synchronized void video(long now){lastVideo=now;if(awaitingRenderSince<0)awaitingRenderSince=now;}
    public synchronized void rendered(long now){if(connected){lastRendered=now;hasImage=true;recovering=false;awaitingRenderSince=-1;}}
    public synchronized void reconfigure(){lastRendered=-1;lastVideo=-1;recovering=false;awaitingRenderSince=-1;}
    public synchronized void recovering(){recovering=true;}
    public synchronized void disconnected(){connected=false;captureActive=false;lastRendered=-1;}
    public synchronized boolean hasImage(){return hasImage;}
    public synchronized void clear(){disconnected();hasImage=false;}
    public synchronized Mode mode(long now){
        if(!connected)return Mode.DISCONNECTED;
        if(heartbeat<0||now-heartbeat>4500)return Mode.DISCONNECTED;
        if(!captureActive)return lastRendered<0?Mode.WAITING:Mode.CAPTURE_STALLED;
        if(recovering)return Mode.RECOVERING;
        if(lastRendered<0)return Mode.WAITING;
        if(now-lastRendered<1500)return Mode.LIVE;
        if(lastVideo>=0&&now-lastVideo<1500&&awaitingRenderSince>=0&&now-awaitingRenderSince>=1500)return Mode.RECOVERING;
        return Mode.HOLDING; // Still screen: keep the actual last rendered image, not an invented frame.
    }
    public static boolean showsVideo(Mode mode){return mode==Mode.LIVE||mode==Mode.HOLDING;}
}
