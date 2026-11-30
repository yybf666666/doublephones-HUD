package com.yeye.lanhud;

import java.io.*;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Versioned bounded framing, mutual possession proof, HKDF and AES-GCM video transport. */
public final class Wire {
    public static final int CONFIG=1, FRAME=2, PING=3, CAPTURE_STATE=4, RENDER_ACK=5, MAX_PACKET=4*1024*1024;
    private static final int MAGIC=0x4c485537;
    private static final SecureRandom RANDOM=new SecureRandom();
    public static byte[] secret() { byte[] b=new byte[16];RANDOM.nextBytes(b);return b; }
    private static byte[] mac(byte[] key,byte[]... parts) throws GeneralSecurityException {
        Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));for(byte[] b:parts)m.update(b);return m.doFinal();
    }
    private static byte[] label(String s) { return s.getBytes(java.nio.charset.StandardCharsets.US_ASCII); }
    private static byte[] key(byte[] token,byte[] a,byte[] b) throws GeneralSecurityException {
        byte[] salt=new byte[a.length+b.length];System.arraycopy(a,0,salt,0,a.length);System.arraycopy(b,0,salt,a.length,b.length);
        return mac(mac(salt,token),label("LanHUD video key v7"),new byte[]{1});
    }
    public static Session connect(Socket s,byte[] token) throws IOException,GeneralSecurityException {
        DataInputStream in=new DataInputStream(s.getInputStream());DataOutputStream out=new DataOutputStream(s.getOutputStream());
        if(in.readInt()!=MAGIC)throw new IOException("Wrong protocol");
        byte[] a=new byte[16],b=secret(),proof=new byte[32];in.readFully(a);
        out.write(b);out.write(mac(token,label("client"),a,b));out.flush();in.readFully(proof);
        if(!MessageDigest.isEqual(proof,mac(token,label("server"),a,b)))throw new GeneralSecurityException("Pairing proof failed");
        return new Session(s,in,out,key(token,a,b),true);
    }
    public static Session accept(Socket s,byte[] token) throws IOException,GeneralSecurityException {
        DataInputStream in=new DataInputStream(s.getInputStream());DataOutputStream out=new DataOutputStream(s.getOutputStream());
        byte[] a=secret(),b=new byte[16],proof=new byte[32];out.writeInt(MAGIC);out.write(a);out.flush();
        in.readFully(b);in.readFully(proof);
        if(!MessageDigest.isEqual(proof,mac(token,label("client"),a,b))){out.write(new byte[32]);out.flush();throw new GeneralSecurityException("Pairing proof failed");}
        out.write(mac(token,label("server"),a,b));out.flush();return new Session(s,in,out,key(token,a,b),false);
    }
    public static final class Packet {
        public final int kind,width,height,flags;
        public final long pts;
        public final byte[] data,extra;
        private Packet(int k,int w,int h,int f,long p,byte[] d,byte[] e) { kind=k;width=w;height=h;flags=f;pts=p;data=d;extra=e; }
        public static Packet config(int w,int h,byte[] a,byte[] b) { return new Packet(CONFIG,w,h,0,0,a,b); }
        public static Packet frame(long p,int flags,byte[] b) { return new Packet(FRAME,0,0,flags,p,b,new byte[0]); }
        public Packet stamped(long token){if(kind!=FRAME)throw new IllegalArgumentException("Frame only");return new Packet(kind,width,height,flags,pts,data,ByteBuffer.allocate(8).putLong(token).array());}
        public long token(){return extra.length==8?ByteBuffer.wrap(extra).getLong():0;}
        public static Packet renderAck(long token){return new Packet(RENDER_ACK,0,0,0,token,new byte[0],new byte[0]);}
        public static Packet captureState(boolean active){return new Packet(CAPTURE_STATE,0,0,active?1:0,0,new byte[0],new byte[0]);}
        public static Packet ping() { return new Packet(PING,0,0,0,0,new byte[0],new byte[0]); }
        public byte[] encode() throws IOException {
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();DataOutputStream o=new DataOutputStream(buffer);
            o.writeInt(kind);o.writeInt(width);o.writeInt(height);o.writeInt(flags);o.writeLong(pts);
            o.writeInt(data.length);o.write(data);o.writeInt(extra.length);o.write(extra);o.flush();
            byte[] result=buffer.toByteArray();if(result.length>MAX_PACKET-16)throw new IOException("Packet too large");return result;
        }
        public static Packet decode(byte[] bytes) throws IOException {
            if(bytes.length>MAX_PACKET || bytes.length<32)throw new IOException("Invalid packet");
            DataInputStream i=new DataInputStream(new ByteArrayInputStream(bytes));
            int k=i.readInt(),w=i.readInt(),h=i.readInt(),f=i.readInt();long pts=i.readLong();
            byte[] a=blob(i),b=blob(i);
            if(i.available()!=0)throw new IOException("Trailing bytes");
            if(k==CONFIG) {
                if(w<16||h<16||w>3840||h>3840||(long)w*h>8294400||a.length==0||a.length>65536||b.length>65536)throw new IOException("Invalid video config");
            } else if(k==FRAME) { if(a.length==0||(b.length!=0&&b.length!=8))throw new IOException("Invalid frame"); }
            else if(k==RENDER_ACK){if(pts<=0||a.length!=0||b.length!=0)throw new IOException("Invalid render ack");}
            else if(k==CAPTURE_STATE){if((f!=0&&f!=1)||a.length!=0||b.length!=0)throw new IOException("Invalid capture state");}
            else if(k!=PING||a.length!=0||b.length!=0)throw new IOException("Unknown packet");
            return new Packet(k,w,h,f,pts,a,b);
        }
        private static byte[] blob(DataInputStream i) throws IOException {
            int n=i.readInt();if(n<0||n>i.available())throw new IOException("Invalid blob length");byte[] b=new byte[n];i.readFully(b);return b;
        }
    }
    public static final class Crypto {
        private final byte[] key;
        private long sequence;
        public Crypto(byte[] k) { key=Arrays.copyOf(k,k.length); }
        public byte[] apply(byte[] input,boolean encrypt) throws GeneralSecurityException {
            if(sequence==Long.MAX_VALUE)throw new GeneralSecurityException("Sequence exhausted");
            byte[] iv=ByteBuffer.allocate(12).putInt(MAGIC).putLong(sequence++).array();
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(encrypt?Cipher.ENCRYPT_MODE:Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));
            c.updateAAD(label("LanHUD frame v7"));return c.doFinal(input);
        }
    }
    public static final class Session implements Closeable {
        public final Socket socket;
        private final DataInputStream in;private final DataOutputStream out;private final Crypto outgoing,incoming;
        private final byte[] header=new byte[4];private int headerRead,payloadRead;private byte[] payload;
        public volatile long lastProgressNanos=System.nanoTime();
        Session(Socket s,DataInputStream i,DataOutputStream o,byte[] key) { socket=s;in=i;out=o;outgoing=new Crypto(key);incoming=new Crypto(key); }
        Session(Socket s,DataInputStream i,DataOutputStream o,byte[] key,boolean client)throws GeneralSecurityException{
            socket=s;in=i;out=o;
            byte[] forward=mac(key,label("client-to-server")),reverse=mac(key,label("server-to-client"));
            outgoing=new Crypto(client?forward:reverse);incoming=new Crypto(client?reverse:forward);
        }
        // Independent directional keys and counters make concurrent encrypted feedback safe.
        public synchronized void write(Packet p) throws IOException,GeneralSecurityException { byte[] b=outgoing.apply(p.encode(),true);out.writeInt(b.length);out.write(b);out.flush(); }
        public Packet read() throws IOException,GeneralSecurityException {
            while(headerRead<4){int n=in.read(header,headerRead,4-headerRead);if(n<0)throw new EOFException();headerRead+=n;lastProgressNanos=System.nanoTime();}
            if(payload==null){int n=ByteBuffer.wrap(header).getInt();if(n<48||n>MAX_PACKET)throw new IOException("Invalid frame size");payload=new byte[n];}
            while(payloadRead<payload.length){int n=in.read(payload,payloadRead,payload.length-payloadRead);if(n<0)throw new EOFException();payloadRead+=n;lastProgressNanos=System.nanoTime();}
            byte[] complete=payload;payload=null;payloadRead=0;headerRead=0;
            return Packet.decode(incoming.apply(complete,false));
        }
        public Packet readHolding(java.util.function.BooleanSupplier keepOpen)throws IOException,GeneralSecurityException{
            while(keepOpen.getAsBoolean()){
                try{return read();}catch(java.net.SocketTimeoutException timeout){/* idle is not a reason to disconnect */}
            }
            throw new java.io.InterruptedIOException("Receiver explicitly stopped");
        }
        @Override public void close() throws IOException { socket.close(); }
    }
    private Wire() {}
}
