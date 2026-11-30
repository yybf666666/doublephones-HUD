package com.yeye.lanhud;

import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Product readHolding survives a fully silent authenticated socket beyond the old 30-second cutoff. */
public final class HoldChecks {
    public static void main(String[] args)throws Exception{
        byte[] secret=Pairing.derive("HoldPicture2026");AtomicBoolean running=new AtomicBoolean(true);
        CountDownLatch first=new CountDownLatch(1),resumed=new CountDownLatch(1);AtomicReference<Throwable> error=new AtomicReference<>();
        AtomicInteger count=new AtomicInteger();ReceiveHealth health=new ReceiveHealth();
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            Thread reader=new Thread(()->{
                try(Socket socket=server.accept()){
                    socket.setSoTimeout(100);Wire.Session session=Wire.accept(socket,secret);health.connected(0);
                    Wire.Packet a=session.readHolding(running::get);if(a.pts!=1)throw new AssertionError("initial frame");health.rendered(1);count.incrementAndGet();first.countDown();
                    Wire.Packet b=session.readHolding(running::get);if(b.pts!=2)throw new AssertionError("resumed frame");count.incrementAndGet();resumed.countDown();
                    try{session.readHolding(running::get);if(running.get())throw new AssertionError("expected explicit stop");}
                    catch(InterruptedIOException expected){if(running.get())throw expected;}
                    health.clear();
                }catch(Throwable e){error.set(e);first.countDown();resumed.countDown();}
            },"hold-read-test");reader.start();
            try(Socket socket=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort())){
                socket.setSoTimeout(2000);Wire.Session sender=Wire.connect(socket,secret);sender.write(Wire.Packet.frame(1,1,new byte[]{1}));
                if(!first.await(5,TimeUnit.SECONDS))throw new AssertionError("no initial frame");
                long start=System.nanoTime();int checks=0;
                while(System.nanoTime()-start<40_000_000_000L){
                    if(error.get()!=null)throw new AssertionError(error.get());
                    if(!health.hasImage())throw new AssertionError("image cleared while peer completely silent");checks++;Thread.sleep(100);
                }
                sender.write(Wire.Packet.frame(2,1,new byte[]{2}));if(!resumed.await(5,TimeUnit.SECONDS))throw new AssertionError("did not resume same socket");
                running.set(false);reader.join(2000);
                if(reader.isAlive())throw new AssertionError("manual stop did not cancel read");
                if(error.get()!=null)throw new AssertionError(error.get());
                if(count.get()!=2||health.hasImage())throw new AssertionError("explicit exit must clear image");
                System.out.println("PASS: 40s completely silent authenticated TCP connection retained; "+checks+" image-preservation checks; same-socket resume; explicit stop cancelled read and cleared image. No Android codec/PixelCopy execution.");
            }finally{running.set(false);}
        }
    }
}
