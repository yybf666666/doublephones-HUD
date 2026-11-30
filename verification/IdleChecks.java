package com.yeye.lanhud;

import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class IdleChecks {
    private static int assertions;
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);assertions++;}
    public static int run()throws Exception{
        ReceiveHealth health=new ReceiveHealth();check(!ReceiveHealth.showsVideo(health.mode(100)),"no frame before connection");
        health.connected(100);health.heartbeat(true,100);check(health.mode(100)==ReceiveHealth.Mode.WAITING,"do not invent first frame");
        health.video(100);health.rendered(120);check(health.mode(200)==ReceiveHealth.Mode.LIVE,"moving image visible");
        for(long now=1000;now<=7_200_000;now+=1000){
            health.heartbeat(true,now);
            if(now>=2000)check(health.mode(now)==ReceiveHealth.Mode.HOLDING&&ReceiveHealth.showsVideo(health.mode(now)),"two hour idle screen remains visible with capture heartbeats");
        }
        health.video(7_200_100);check(health.mode(7_200_100)==ReceiveHealth.Mode.HOLDING,"resume does not flash black while next frame pending");
        health.rendered(7_200_150);check(health.mode(7_200_200)==ReceiveHealth.Mode.LIVE,"resume animation without reconnect");
        health.heartbeat(false,7_201_000);check(!ReceiveHealth.showsVideo(health.mode(7_201_000)),"capture failure not disguised as still frame");
        health.heartbeat(true,7_202_000);health.recovering();check(health.mode(7_202_000)==ReceiveHealth.Mode.RECOVERING,"decoder recovery not disguised as static");
        health.rendered(7_202_100);check(health.mode(7_207_000)==ReceiveHealth.Mode.DISCONNECTED,"missing heartbeat masks old image");
        health.heartbeat(true,7_207_000);health.video(7_207_000);health.video(7_208_700);health.heartbeat(true,7_208_700);
        check(health.mode(7_208_700)==ReceiveHealth.Mode.RECOVERING,"video packets without render callback not treated as idle screen");
        health.disconnected();check(!ReceiveHealth.showsVideo(health.mode(7_208_800)),"explicit disconnect masks image");
        check(health.hasImage(),"image survives genuine network disconnect");
        health.connected(7_300_000);check(health.hasImage(),"image survives re-pairing");
        health.reconfigure();check(health.hasImage(),"image survives codec reconfiguration");
        health.heartbeat(false,8_000_000);check(health.hasImage(),"capture timeout does not clear held image");
        health.clear();check(!health.hasImage(),"explicit receiver exit clears retained image");
        Wire.Packet heartbeat=Wire.Packet.decode(Wire.Packet.captureState(true).encode());check(heartbeat.kind==Wire.CAPTURE_STATE&&heartbeat.flags==1,"capture state packet round trip");
        check(Wire.Packet.decode(Wire.Packet.captureState(false).encode()).flags==0,"stopped capture packet");
        return assertions;
    }
    public static void main(String[] args)throws Exception{
        int seconds=args.length==0?90:Integer.parseInt(args[0]);
        byte[] secret=Pairing.derive("IdleScreen2026");AtomicBoolean running=new AtomicBoolean(true),keyWanted=new AtomicBoolean(true);
        AtomicReference<String> fatal=new AtomicReference<>();AtomicReference<Socket> peer=new AtomicReference<>();
        AtomicInteger packets=new AtomicInteger(),videos=new AtomicInteger(),connections=new AtomicInteger(),holdChecks=new AtomicInteger();
        AtomicReference<Throwable> error=new AtomicReference<>();
        try(ServerSocket server=new ServerSocket(0,2,InetAddress.getLoopbackAddress())){
            server.setSoTimeout(2000);
            Thread receiver=new Thread(()->{
                ReceiveHealth health=new ReceiveHealth();
                try(Socket socket=server.accept()){
                    peer.set(socket);socket.setSoTimeout(1000);Wire.Session channel=Wire.accept(socket,secret);connections.incrementAndGet();health.connected(now());
                    while(running.get()){
                        Wire.Packet packet;try{packet=channel.read();}catch(SocketTimeoutException timeout){continue;}
                        long now=now();packets.incrementAndGet();
                        if(packet.kind==Wire.CAPTURE_STATE){health.heartbeat(packet.flags==1,now);
                            if(videos.get()==1&&ReceiveHealth.showsVideo(health.mode(now))&&health.mode(now)==ReceiveHealth.Mode.HOLDING)holdChecks.incrementAndGet();
                        }else if(packet.kind==Wire.FRAME){health.video(now);health.rendered(now);videos.incrementAndGet();}
                    }
                }catch(Throwable e){if(running.get())error.set(e);}
            },"idle-test-receiver");receiver.setDaemon(true);receiver.start();
            StreamTransport transport=new StreamTransport(new Endpoint("127.0.0.1",server.getLocalPort(),"IdleScreen2026"),secret,new StreamTransport.Listener(){
                public void state(String m){}public void keyframe(){keyWanted.set(true);}public void fatal(String m){fatal.set(m);}
            });transport.configure(Wire.Packet.config(1280,576,new byte[]{0,0,1,103},new byte[]{0,0,1,104}));transport.start();
            long start=now(),deadline=start+seconds*1000L;boolean first=false,resumed=false;
            try{
                while(now()<deadline){
                    transport.captureTick();
                    if(transport.connected()&&!first){transport.offer(Wire.Packet.frame(0,1,new byte[]{1,2,3}));first=true;}
                    // Absolutely no video frames during the long still period; only capture liveness.
                    if(first&&!resumed&&now()-start>(seconds-10)*1000L){transport.offer(Wire.Packet.frame(33333,1,new byte[]{4,5,6}));resumed=true;}
                    Thread.sleep(20);
                }
                if(error.get()!=null)throw new AssertionError(error.get());
                check(fatal.get()==null,"no fatal disconnect");check(connections.get()==1,"idle/resume uses one connection");
                check(videos.get()==2,"exactly one initial frame and one resumed frame");check(holdChecks.get()>(seconds-15)/2,"idle view kept visible by capture state");
                System.out.println("PASS: "+seconds+"s REAL TCP idle/resume; "+connections+" connection; "+videos+" synthetic video frames; "+packets+" packets; "+holdChecks+" heartbeat checks kept held frame visible; Android codec/UI not exercised");
            }finally{running.set(false);transport.close();Socket socket=peer.get();if(socket!=null)socket.close();}
        }
    }
    private static long now(){return System.nanoTime()/1_000_000;}
}
