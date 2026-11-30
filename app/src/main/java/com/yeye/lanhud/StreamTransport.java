package com.yeye.lanhud;

import java.io.*;
import java.net.*;
import java.security.GeneralSecurityException;

/** Reconnect sockets without ending the owning screen-capture session. Android-free for integration tests. */
public final class StreamTransport implements AutoCloseable {
    public interface Listener {void state(String message);void keyframe();void fatal(String message);default void feedback(long millis){}}
    private final Endpoint endpoint;private final byte[] secret;private final Listener listener;
    private final AckTracker acknowledgements=new AckTracker();
    private final FrameQueue queue=new FrameQueue();private final Object stateLock=new Object();
    private volatile boolean running=true,connected;private volatile Socket socket;
    private volatile long captureTickNanos;
    private volatile String lastIssue="";
    public String lastIssue(){return lastIssue;}
    private volatile long writingSince;private Wire.Packet config;
    private Thread writer;
    public StreamTransport(Endpoint e,byte[] key,Listener l){endpoint=e;secret=key;listener=l;}
    public void start(){writer=new Thread(this::loop,"HUD-transport");writer.start();}
    public void captureTick(){captureTickNanos=System.nanoTime();}
    public boolean connected(){return connected;}
    public long waitingFeedbackMillis(){return acknowledgements.waitingMillis(System.nanoTime());}
    public void configure(Wire.Packet c){synchronized(stateLock){config=c;queue.reconfigure(c);}listener.keyframe();}
    public boolean offer(Wire.Packet p){synchronized(stateLock){if(!connected)return true;return queue.offer(p.stamped(System.nanoTime()),(p.flags&1)!=0);}}
    public static long retryDelay(int attempt){return Math.min(5000L,500L<<Math.min(Math.max(0,attempt),4));}
    private void loop(){int attempt=0;
        while(running){
            try{
                listener.state(attempt==0?"正在连接接收端…":"连接中断，正在自动重连；共享授权仍在运行…");
                Socket next=new Socket();socket=next;next.setTcpNoDelay(true);next.setKeepAlive(true);next.setSendBufferSize(262144);next.setSoTimeout(8000);
                next.connect(new InetSocketAddress(endpoint.host,endpoint.port),5000);
                if(!running)break;
                Wire.Session channel=Wire.connect(next,secret);attempt=0;acknowledgements.clear();
                Thread feedback=new Thread(()->readFeedback(channel,next),"HUD-feedback-reader");feedback.start();
                synchronized(stateLock){connected=true;queue.beginReconfigure();if(config!=null)queue.reconfigure(config);}
                listener.keyframe();listener.state("正在持续发送 · 短暂断网将自动重连");
                Wire.Packet sentConfig=null;long stateSent=0;
                while(running&&connected){
                    Wire.Packet packet=queue.poll(750);if(packet==null)packet=Wire.Packet.ping();
                    writingSince=System.nanoTime();
                    if(stateSent==0||writingSince-stateSent>=750_000_000L){
                        channel.write(Wire.Packet.captureState(captureTickNanos!=0&&writingSince-captureTickNanos<4_000_000_000L));stateSent=writingSince;
                    }
                    if(packet.kind==Wire.CONFIG)sentConfig=packet;
                    // Every IDR can reinitialize a receiver after a local decoder failure.
                    if(packet.kind==Wire.FRAME&&(packet.flags&1)!=0&&sentConfig!=null)channel.write(sentConfig);
                    if(packet.kind==Wire.FRAME)acknowledgements.sent(packet.token(),System.nanoTime());
                    channel.write(packet);writingSince=0;
                }
            }catch(GeneralSecurityException e){if(running)listener.fatal("配对校验失败，请核对两端版本与自定义配对码");break;}
            catch(Exception e){lastIssue=e.getClass().getSimpleName()+" / "+String.valueOf(e.getMessage());if(running)listener.state("网络暂时中断，正在重连…");}
            finally{synchronized(stateLock){connected=false;queue.beginReconfigure();}writingSince=0;disconnect();}
            if(running)try{Thread.sleep(retryDelay(attempt++));}catch(InterruptedException e){Thread.currentThread().interrupt();break;}
        }
    }
    private void readFeedback(Wire.Session channel,Socket owner){
        try{while(running&&socket==owner){Wire.Packet packet=channel.readHolding(()->running&&socket==owner);
            if(packet.kind==Wire.RENDER_ACK){long elapsed=acknowledgements.acknowledge(packet.pts,System.nanoTime());if(elapsed>=0)listener.feedback(elapsed);}
        }}catch(Exception error){if(running&&socket==owner)try{owner.close();}catch(IOException ignored){}}
    }
    private void disconnect(){Socket s=socket;if(s!=null)try{s.close();}catch(IOException ignored){}}
    @Override public void close(){running=false;connected=false;disconnect();if(writer!=null)writer.interrupt();}
}
