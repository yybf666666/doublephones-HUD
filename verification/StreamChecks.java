package com.yeye.lanhud;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class StreamChecks {
    private static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
    public static int unitChecks() throws Exception {
        VideoInbox inbox=new VideoInbox();Wire.Packet c=Wire.Packet.config(1280,576,new byte[]{1},new byte[]{2});
        check(inbox.configure(c),"first config");check(!inbox.offer(Wire.Packet.frame(0,0,new byte[]{1})),"need key initially");
        check(inbox.offer(Wire.Packet.frame(0,1,new byte[]{1})),"accept initial IDR");
        check(!inbox.configure(Wire.Packet.config(1280,576,new byte[]{1},new byte[]{2}))&&inbox.size()==1,"repeated config preserves queued video");
        for(int n=0;n<100000;n++)inbox.offer(Wire.Packet.frame(n, n%30==0?1:0,new byte[]{1}));
        check(inbox.size()<=4,"slow decoder inbox bounded");
        inbox.recover();check(!inbox.offer(Wire.Packet.frame(1,0,new byte[]{1})),"drop P after decoder recovery");
        Wire.Packet next=Wire.Packet.config(576,1280,new byte[]{3},new byte[]{4});inbox.configure(next);
        check(inbox.offer(Wire.Packet.frame(2,1,new byte[]{1}))&&inbox.poll(1).config==next,"frame associated with exact config after rotation");
        PresentationClock clock=new PresentationClock();long previous=-1;
        for(int n=0;n<864000;n++){
            long source=(n%108000)*33333L;
            if(n%13==0)source-=33333;
            long normalized=clock.next(source);check(normalized>previous,"eight-hour simulated timeline monotonic");previous=normalized;
        }
        check(StreamTransport.retryDelay(0)==500&&StreamTransport.retryDelay(100)==5000,"bounded reconnect backoff");
        partialTimeouts();return 864011;
    }
    private static void partialTimeouts() throws Exception {
        byte[] key=new byte[32];Arrays.fill(key,(byte)3);AtomicInteger timeouts=new AtomicInteger();
        ExecutorService executor=Executors.newSingleThreadExecutor();
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            Future<?> reader=executor.submit(()->{
                try(Socket socket=server.accept()){
                    socket.setSoTimeout(40);Wire.Session session=new Wire.Session(socket,new DataInputStream(socket.getInputStream()),new DataOutputStream(socket.getOutputStream()),key);
                    for(int n=0;n<2;n++)while(true){try{Wire.Packet packet=session.read();check(packet.pts==n&&packet.data[0]==42,"fragmented packet integrity");break;}catch(SocketTimeoutException e){timeouts.incrementAndGet();}}
                }catch(Exception e){throw new RuntimeException(e);}
            });
            try(Socket socket=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort())){
                Wire.Crypto crypto=new Wire.Crypto(key);OutputStream out=socket.getOutputStream();
                for(int n=0;n<2;n++){
                    byte[] payload=crypto.apply(Wire.Packet.frame(n,1,new byte[]{42,43,44}).encode(),true);byte[] header=ByteBuffer.allocate(4).putInt(payload.length).array();
                    out.write(header,0,1);out.flush();Thread.sleep(120);
                    out.write(header,1,3);out.write(payload,0,7);out.flush();Thread.sleep(120);
                    out.write(payload,7,payload.length-7);out.flush();
                }
                reader.get(5,TimeUnit.SECONDS);check(timeouts.get()>=4,"timeouts exercised mid header and payload");
            }
        }finally{executor.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{
        int seconds=args.length>0?Integer.parseInt(args[0]):180;
        byte[] secret=Pairing.derive("Continuous2026");AtomicBoolean running=new AtomicBoolean(true),forceKey=new AtomicBoolean();
        AtomicInteger sessions=new AtomicInteger(),frames=new AtomicInteger(),configs=new AtomicInteger();AtomicReference<String> fatal=new AtomicReference<>();
        AtomicReference<Socket> accepted=new AtomicReference<>();
        try(ServerSocket server=new ServerSocket(0,4,InetAddress.getLoopbackAddress())){
            server.setSoTimeout(500);
            Thread receiver=new Thread(()->{
                while(running.get()){
                    try(Socket socket=server.accept()){
                        accepted.set(socket);socket.setReceiveBufferSize(65536);socket.setSoTimeout(1000);
                        Wire.Session channel=Wire.accept(socket,secret);int connection=sessions.incrementAndGet(),local=0;boolean configured=false;
                        while(running.get()){
                            Wire.Packet packet;try{packet=channel.read();}catch(SocketTimeoutException timeout){continue;}
                            if(packet.kind==Wire.CONFIG){configs.incrementAndGet();configured=true;}
                            else if(packet.kind==Wire.FRAME){check(configured,"config before reconnect frames");frames.incrementAndGet();local++;
                                if(connection==1&&local==40)break; // real EOF/reconnect
                                if(connection==2&&local==40)Thread.sleep(15000); // verify blocked write remains on same connection
                            }
                        }
                    }catch(SocketTimeoutException timeout){}
                    catch(Exception e){if(running.get()&&!(e instanceof IOException))throw new RuntimeException(e);}
                }
            },"test-receiver");receiver.setDaemon(true);receiver.start();
            Endpoint endpoint=new Endpoint("127.0.0.1",server.getLocalPort(),"Continuous2026");
            StreamTransport transport=new StreamTransport(endpoint,secret,new StreamTransport.Listener(){
                public void state(String message){}public void keyframe(){forceKey.set(true);}public void fatal(String message){fatal.set(message);}
            });
            transport.configure(Wire.Packet.config(1280,576,new byte[]{0,0,1,103},new byte[]{0,0,1,104}));transport.start();
            long start=System.nanoTime(),deadline=start+seconds*1_000_000_000L;int generated=0;
            try{
                while(System.nanoTime()<deadline){
                    byte[] data=new byte[8192];Arrays.fill(data,(byte)generated);
                    boolean key=forceKey.getAndSet(false)||generated%30==0;
                    transport.offer(Wire.Packet.frame(generated*33333L,key?1:0,data));generated++;
                    if(generated%900==0)System.out.println("Progress "+((System.nanoTime()-start)/1_000_000_000L)+"s: sessions="+sessions+", receivedFrames="+frames);
                    Thread.sleep(33);
                }
                check(fatal.get()==null,"no fatal stop");check(sessions.get()==2,"EOF reconnects once; blocked write does not force reconnect");
                check(frames.get()>seconds*10,"stream continued after recovery");check(configs.get()>=sessions.get(),"config resent after reconnect");
                System.out.println("PASS: "+seconds+"s REAL TCP soak; "+sessions+" authenticated connections; "+frames+" synthetic frames; EOF reconnected; 15s blocked reader preserved connection; recording/codec not exercised");
            }finally{running.set(false);transport.close();Socket socket=accepted.get();if(socket!=null)socket.close();}
        }
    }
}
