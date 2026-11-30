import com.yeye.lanhud.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;

public class CoreCheck {
    private static int count;
    static void check(boolean b,String m){if(!b)throw new AssertionError(m);count++;}
    interface Action {void run() throws Exception;}
    static void rejects(Action a,String m) throws Exception {boolean rejected=false;try{a.run();}catch(Exception e){rejected=true;}check(rejected,m);}
    static void transform(){
        float[] m=HudGeometry.matrix(100,200,100,200,true);
        check(Arrays.equals(m,new float[]{1,0,0,0,-1,200,0,0,1}),"180 then horizontal must equal vertical reflection");
        check(m[0]*0+m[2]==0&&m[4]*0+m[5]==200,"top-left maps bottom-left");
        check(m[0]*100+m[2]==100&&m[4]*200+m[5]==0,"bottom-right maps top-right");
        float[] fitted=HudGeometry.matrix(200,100,100,200,true);
        check(fitted[0]==1&&fitted[4]==-0.25f&&fitted[5]==125,"aspect ratio maintained");
        check(HudGeometry.matrix(100,200,100,200,false)[4]==1,"normal mode is identity");
    }
    static void rotationSizes() throws Exception {
        for(int max:new int[]{1280,960,640}){
            CaptureSize portrait=CaptureSize.fit(1440,3120,max),landscape=CaptureSize.fit(3120,1440,max);
            check(portrait.width==landscape.height&&portrait.height==landscape.width,"rotation swaps aligned dimensions");
            check(landscape.width<=max&&landscape.width%16==0&&landscape.height%16==0,"landscape codec alignment");
            check(portrait.width>0&&portrait.height>0,"nonzero portrait");
        }
        check(CaptureSize.fit(1920,1080,1280).equals(CaptureSize.fit(1920,1080,1280)),"same size avoids needless encoder rebuild");
        rejects(()->CaptureSize.fit(0,1080,1280),"invalid source dimensions rejected");
    }
    static void resolutions() throws Exception {
        check(Arrays.equals(ResolutionChoice.PRESETS,new int[]{0,-2,720,1080}),"exactly four requested choices");
        CaptureSize low=ResolutionChoice.size(3168,1440,0),hd=ResolutionChoice.size(1440,3168,720),fhd=ResolutionChoice.size(1440,3168,1080);
        check(low.width==1280&&low.height==576,"low latency preserves original 1280x576 landscape profile");
        check(ResolutionChoice.size(1440,3168,0).width==576,"legacy profile rotates and fits source");
        check(hd.width==720&&hd.height==1584,"SD phone aspect");check(fhd.width==1080&&fhd.height==2376,"HD phone aspect");
        check(ResolutionChoice.size(640,1280,1080).width==640,"does not upscale");
        rejects(()->ResolutionChoice.validate(-1),"native option removed");
        rejects(()->ResolutionChoice.candidates(-2),"adaptive must resolve to actual quality before encoding");
        check(Wire.Packet.decode(Wire.Packet.config(1080,2376,new byte[]{1},new byte[]{2}).encode()).height==2376,"HD wire bounds");
        byte[] large=new byte[2*1024*1024+64];large[large.length-1]=42;
        check(Wire.Packet.decode(Wire.Packet.frame(1,1,large).encode()).data[large.length-1]==42,"large quality frame roundtrip");
        rejects(()->Wire.Packet.frame(1,1,new byte[Wire.MAX_PACKET]).encode(),"oversized frame rejected");
    }
    static void crypto() throws Exception {
        byte[] key=new byte[32];new SecureRandom().nextBytes(key);
        Wire.Crypto tx=new Wire.Crypto(key),rx=new Wire.Crypto(key);
        byte[] original=Wire.Packet.frame(1234,1,new byte[]{1,2,3}).encode();
        byte[] a=tx.apply(original,true);
        check(Arrays.equals(original,rx.apply(a,false)),"GCM round trip");
        rejects(()->rx.apply(a,false),"replay rejected by sequence");
        Wire.Crypto tx2=new Wire.Crypto(key),rx2=new Wire.Crypto(key);byte[] changed=tx2.apply(original,true);changed[5]^=1;
        rejects(()->rx2.apply(changed,false),"modified ciphertext rejected");
        rejects(()->Wire.Packet.decode(new byte[3]),"truncated packet");
        byte[] invalid=Wire.Packet.config(100000,720,new byte[]{1},new byte[0]).encode();
        rejects(()->Wire.Packet.decode(invalid),"oversized dimensions");
        byte[] valid=Wire.Packet.ping().encode();byte[] trailing=Arrays.copyOf(valid,valid.length+1);
        rejects(()->Wire.Packet.decode(trailing),"trailing data");
        valid[24]=(byte)127;
        byte[] malformed=valid;rejects(()->Wire.Packet.decode(malformed),"malformed blob length");
    }
    static void pairing() throws Exception {
        String custom="HUD2026";byte[] secret=Pairing.derive(custom);String code=Endpoint.code("192.168.1.5",43210,custom);
        Endpoint e=Endpoint.parse(code);check(e.port==43210&&Arrays.equals(e.secret(),secret),"connection code round trip");
        check(e.pairingCode.equals(custom),"custom code preserved");
        check(Arrays.equals(Pairing.derive("  HUD2026  "),secret),"outer whitespace normalized");
        check(!Arrays.equals(Pairing.derive("hud2026"),secret),"code is case-sensitive");
        rejects(()->Pairing.validate("12345"),"short code rejected");
        rejects(()->Pairing.validate("x".repeat(33)),"long code rejected");
        rejects(()->Pairing.validate("hello world"),"internal whitespace rejected");
        rejects(()->Pairing.validate("hello#world"),"delimiter rejected");
        check(Pairing.validate("123456").equals("123456"),"six digit custom code accepted");
        check(Pairing.validate("My-HUD_1").equals("My-HUD_1"),"letters and allowed punctuation accepted");
        rejects(()->Endpoint.parse(code.replace("192.168.1.5","8.8.8.8")),"public host rejected");
        rejects(()->Endpoint.parse("192.168.1.5:1#AAAA"),"invalid port/token rejected");
        check(Endpoint.local("10.0.0.1")&&Endpoint.local("172.31.3.2")&&!Endpoint.local("172.32.0.1")&&!Endpoint.local("192.168.256.1"),"LAN address boundaries");
    }
    static void queue() throws Exception {
        FrameQueue q=new FrameQueue();Wire.Packet p=Wire.Packet.frame(0,0,new byte[]{1}),k=Wire.Packet.frame(0,1,new byte[]{2});
        for(int i=0;i<4;i++)check(q.offer(p,false),"queue accepts bounded frame");
        check(!q.offer(p,false)&&q.size()==4,"queue bounded");q.poll(1);
        check(!q.offer(p,false),"P frames rejected after loss");check(q.offer(k,true),"keyframe resumes after loss");
        q.poll(1);check(q.offer(p,false),"P frames accepted after keyframe");
        q.beginReconfigure();check(q.size()==0,"rotation clears queued old video");
        check(!q.offer(p,false),"dependent frames blocked while rotating");
        Wire.Packet config=Wire.Packet.config(1280,576,new byte[]{1},new byte[]{2});
        q.reconfigure(config);check(q.poll(1)==config,"new config precedes new frames");
        check(!q.offer(p,false),"new stream waits for keyframe");
        check(q.offer(k,true)&&q.offer(p,false),"new keyframe resumes dependent frames");
    }
    static void network() throws Exception {
        ExecutorService executor=Executors.newSingleThreadExecutor();byte[] secret=Pairing.derive("myHUD-2026");
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            Future<?> receiver=executor.submit(()->{
                try(Socket socket=server.accept()){
                    socket.setSoTimeout(3000);Wire.Session s=Wire.accept(socket,secret);
                    Wire.Packet config=s.read();check(config.width==720&&config.height==1280,"socket video config");
                    for(int n=0;n<300;n++){
                        if(n==100||n==200){Wire.Packet resized=s.read();check(resized.kind==Wire.CONFIG&&resized.width==(n==100?1280:720),"same-connection rotation config");}
                        Wire.Packet p=s.read();check(p.kind==Wire.FRAME&&p.pts==(n%100)*33333L&&p.data[0]==(byte)n,"ordered encrypted frames "+n);
                    }
                    check(s.read().kind==Wire.PING,"socket heartbeat");
                }catch(Exception e){throw new RuntimeException(e);}
            });
            try(Socket socket=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort())){
                socket.setSoTimeout(3000);Wire.Session s=Wire.connect(socket,Pairing.derive("myHUD-2026"));
                s.write(Wire.Packet.config(720,1280,new byte[]{0,0,1,103},new byte[]{0,0,1,104}));
                for(int n=0;n<300;n++){
                    if(n==100)s.write(Wire.Packet.config(1280,576,new byte[]{0,0,1,103},new byte[]{0,0,1,104}));
                    if(n==200)s.write(Wire.Packet.config(720,1280,new byte[]{0,0,1,103},new byte[]{0,0,1,104}));
                    byte[] payload=new byte[2048];Arrays.fill(payload,(byte)n);s.write(Wire.Packet.frame((n%100)*33333L,n%30==0?1:0,payload));}
                s.write(Wire.Packet.ping());receiver.get(10,TimeUnit.SECONDS);
            }
        }finally{executor.shutdownNow();}
        ExecutorService bad=Executors.newSingleThreadExecutor();
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            Future<Boolean> reject=bad.submit(()->{try(Socket socket=server.accept()){socket.setSoTimeout(3000);try{Wire.accept(socket,secret);return false;}catch(GeneralSecurityException e){return true;}}});
            try(Socket socket=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort())){
                socket.setSoTimeout(3000);rejects(()->Wire.connect(socket,Pairing.derive("wrongCode")),"wrong pairing secret rejected at client");
            }
            check(reject.get(5,TimeUnit.SECONDS),"wrong secret rejected at server");
        }finally{bad.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{
        count+=AdaptiveChecks.run();count+=IdleChecks.run();count+=StreamChecks.unitChecks();transform();rotationSizes();resolutions();crypto();pairing();queue();network();System.out.println("PASS: "+count+" assertions; real TCP encrypted stream (300 frames), pairing rejection, GCM tamper/replay, bounds, keyframe recovery, HUD transform, portrait-landscape-portrait config changes over one TCP session");
    }
}
