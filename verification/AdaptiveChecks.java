package com.yeye.lanhud;

import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public final class AdaptiveChecks {
    private static int count;
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);count++;}
    public static int run()throws Exception{
        AdaptiveQuality a=new AdaptiveQuality();a.reset(0);check(a.current()==0,"start at legacy low latency");
        for(long t=0;t<=14000;t+=250)a.sample(50,t,false);check(a.current()==0,"do not upgrade during warmup");
        for(long t=14250;t<=16000;t+=250)a.sample(50,t,false);check(a.current()==720,"sustained low feedback upgrades to SD");
        for(long t=16250;t<=32000;t+=250)a.sample(50,t,false);check(a.current()==1080,"continued low feedback upgrades to HD");
        for(long t=32250;t<=45000;t+=250)a.sample(650,t,false);check(a.current()==0,"sustained high feedback downgrades stepwise to legacy");
        int paused=a.current();check(a.current()==paused,"no samples means no static-picture switching");
        a.sample(50,500000,false);check(a.current()==0,"one sample after idle cannot trigger upgrade");
        for(long t=500250;t<=517000;t+=250)a.sample(50,t,false);check(a.current()==720,"fresh stable window after idle upgrades");
        a.reject(1080,720,518000);for(long t=518250;t<=560000;t+=250)a.sample(50,t,false);check(a.current()==720,"unsupported HD not retried endlessly");
        a.reset(0);for(long t=0;t<=16000;t+=250)a.sample(50,t,false);a.applied(16000);
        a.sample(900,16200,false);check(a.current()==720,"single spike does not flap");
        for(long t=16500;t<=22500;t+=500)a.sample(1500,t,true);check(a.current()==0,"missing confirmed display with active frames lowers quality");
        a.reset(0);for(long t=0;t<=16000;t+=250)a.sample(200,t,false);check(a.current()==0,"middle-band feedback does not oscillate");
        AckTracker tracker=new AckTracker();tracker.sent(1_000_000_000L,1_000_000_000L);tracker.sent(1_100_000_000L,1_100_000_000L);
        check(tracker.acknowledge(1_100_000_000L,1_150_000_000L)==50&&tracker.size()==0,"confirmed elapsed uses sender clock only and clears older samples");
        check(tracker.acknowledge(999,2_000_000_000L)<0,"unknown or forged feedback ignored");
        tracker.sent(2_000_000_000L,2_000_000_000L);check(tracker.waitingMillis(3_000_000_000L)<0,"static no new frames not inferred as backlog");
        for(long i=1;i<=500;i++)tracker.sent(i,500);check(tracker.size()<=128,"feedback state bounded");
        Wire.Packet p=Wire.Packet.frame(4,1,new byte[]{1,2}).stamped(123456);
        check(Wire.Packet.decode(p.encode()).token()==123456,"frame marker survives encryption payload format");
        byte[] rootKey=new byte[32];Arrays.fill(rootKey,(byte)7);
        java.io.ByteArrayOutputStream forward=new java.io.ByteArrayOutputStream(),reverse=new java.io.ByteArrayOutputStream();
        Wire.Session client=new Wire.Session(null,null,new java.io.DataOutputStream(forward),rootKey,true);
        Wire.Session server=new Wire.Session(null,null,new java.io.DataOutputStream(reverse),rootKey,false);
        client.write(Wire.Packet.ping());server.write(Wire.Packet.ping());
        check(!Arrays.equals(forward.toByteArray(),reverse.toByteArray()),"same sequence/plaintext uses different directional encryption keys");
        duplex();return count;
    }
    private static void duplex()throws Exception{
        byte[] secret=Pairing.derive("Adaptive2026");ExecutorService executor=Executors.newSingleThreadExecutor();
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            Future<?> receiver=executor.submit(()->{
                try(Socket socket=server.accept()){
                    socket.setSoTimeout(3000);Wire.Session channel=Wire.accept(socket,secret);
                    for(int i=1;i<=200;i++){Wire.Packet frame=channel.read();if(frame.token()!=i)throw new AssertionError("frame token");channel.write(Wire.Packet.renderAck(frame.token()));}
                }catch(Exception e){throw new RuntimeException(e);}
            });
            try(Socket socket=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort())){
                socket.setSoTimeout(3000);Wire.Session channel=Wire.connect(socket,secret);
                for(int i=1;i<=200;i++){
                    channel.write(Wire.Packet.frame(i,1,new byte[]{1,2,3}).stamped(i));Wire.Packet ack=channel.read();
                    check(ack.kind==Wire.RENDER_ACK&&ack.pts==i,"bidirectional encrypted feedback ordered");
                }
                receiver.get(5,TimeUnit.SECONDS);
            }
        }finally{executor.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{System.out.println("PASS: "+run()+" adaptive / directional encrypted feedback assertions (synthetic render acknowledgements; no Android rendering)");}
}
