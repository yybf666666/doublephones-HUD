package com.yeye.lanhud;

import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Real TCP + artificial render timing drives the actual product controller; no Android rendering. */
public class AdaptiveScenario {
    public static void main(String[] args)throws Exception{
        byte[] secret=Pairing.derive("AdaptiveScenario2026");AtomicBoolean running=new AtomicBoolean(true),forceKey=new AtomicBoolean(true);
        AtomicReference<Socket> accepted=new AtomicReference<>();AtomicReference<Throwable> error=new AtomicReference<>();AtomicInteger acks=new AtomicInteger();
        AdaptiveQuality controller=new AdaptiveQuality();long started=now();controller.reset(started);
        try(ServerSocket server=new ServerSocket(0,2,InetAddress.getLoopbackAddress())){
            Thread receiver=new Thread(()->{
                try(Socket socket=server.accept()){
                    accepted.set(socket);socket.setSoTimeout(1000);Wire.Session channel=Wire.accept(socket,secret);
                    while(running.get()){
                        Wire.Packet packet=channel.readHolding(running::get);
                        if(packet.kind==Wire.FRAME){long t=now()-started;if(t>=35000&&t<50000)Thread.sleep(350);
                            channel.write(Wire.Packet.renderAck(packet.token()));acks.incrementAndGet();}
                    }
                }catch(Throwable e){if(running.get())error.set(e);}
            },"synthetic-renderer");receiver.setDaemon(true);receiver.start();
            StreamTransport transport=new StreamTransport(new Endpoint("127.0.0.1",server.getLocalPort(),"AdaptiveScenario2026"),secret,new StreamTransport.Listener(){
                public void state(String m){}public void keyframe(){forceKey.set(true);}public void fatal(String m){error.set(new AssertionError(m));}
                public void feedback(long ms){controller.sample(ms,now(),false);}
            });transport.configure(config(0));transport.start();
            int selected=0,frames=0,idleQuality=-1;boolean highSeen=false,downSeen=false;long lastLowerBound=0,lastFrame=0;
            List<String> transitions=new ArrayList<>();transitions.add("0s LOW");
            try{
                while(now()-started<90000){
                    long time=now();transport.captureTick();
                    if(error.get()!=null)throw new AssertionError(error.get());
                    if(time-lastLowerBound>=500){long pending=transport.waitingFeedbackMillis();if(pending>=1200)controller.sample(Math.min(60000,pending),time,true);lastLowerBound=time;}
                    int next=controller.current();
                    if(next!=selected){selected=next;transport.configure(config(selected));controller.applied(time);transitions.add(((time-started)/1000)+"s "+selected);System.out.println("QUALITY "+transitions.get(transitions.size()-1));}
                    if(selected==1080)highSeen=true;if(time-started>35000&&highSeen&&selected<1080)downSeen=true;
                    if(time-started<80000&&time-lastFrame>=100){byte[] data=new byte[2048];Arrays.fill(data,(byte)frames);transport.offer(Wire.Packet.frame(frames*100000L,forceKey.getAndSet(false)||frames%10==0?1:0,data));frames++;lastFrame=time;}
                    if(time-started>=85000){if(idleQuality<0)idleQuality=selected;else if(idleQuality!=selected)throw new AssertionError("idle image changed adaptive quality without new render samples");}
                    Thread.sleep(20);
                }
                if(!highSeen||!downSeen||acks.get()<100)throw new AssertionError("did not observe measured up/down flow");
                System.out.println("PASS: 90s real TCP adaptive scenario; artificial render delay introduced at 35s and removed at 50s; final 10s no frames; "+acks+" feedback packets; transitions="+transitions+". No Android codec/display test.");
            }finally{running.set(false);transport.close();Socket peer=accepted.get();if(peer!=null)peer.close();}
        }
    }
    private static Wire.Packet config(int quality){CaptureSize s=ResolutionChoice.size(3168,1440,quality);return Wire.Packet.config(s.width,s.height,new byte[]{0,0,1,103,(byte)quality},new byte[]{0,0,1,104});}
    private static long now(){return System.nanoTime()/1_000_000;}
}
