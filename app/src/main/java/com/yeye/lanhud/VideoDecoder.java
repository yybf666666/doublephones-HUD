package com.yeye.lanhud;

import android.media.*;
import android.os.*;
import android.view.Surface;
import java.io.IOException;
import java.nio.ByteBuffer;

/** One playback thread owns all codec input, output and lifecycle calls: no shared dequeue lock. */
final class VideoDecoder implements AutoCloseable {
    private MediaCodec codec;private volatile boolean running;
    private final java.util.concurrent.ConcurrentHashMap<Long,Long> tokens=new java.util.concurrent.ConcurrentHashMap<>();
    private final PresentationClock clock=new PresentationClock();
    VideoDecoder(Wire.Packet config,Surface surface,java.util.function.LongConsumer rendered)throws IOException{
        Exception last=null;
        for(boolean lowLatency:new boolean[]{true,false}){
            try{configure(config,surface,rendered,lowLatency);return;}catch(IOException|RuntimeException e){last=e;close();}
        }
        throw new IOException("视频解码配置不可用",last);
    }
    private void configure(Wire.Packet c,Surface surface,java.util.function.LongConsumer rendered,boolean low)throws IOException{
        MediaFormat f=MediaFormat.createVideoFormat("video/avc",c.width,c.height);f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE,Wire.MAX_PACKET);
        f.setByteBuffer("csd-0",ByteBuffer.wrap(c.data));if(c.extra.length>0)f.setByteBuffer("csd-1",ByteBuffer.wrap(c.extra));
        codec=MediaCodec.createDecoderByType("video/avc");
        if(low&&Build.VERSION.SDK_INT>=30&&codec.getCodecInfo().getCapabilitiesForType("video/avc").isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency))f.setFeatureEnabled(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency,true);
        codec.configure(f,surface,null,0);codec.setOnFrameRenderedListener((mc,p,n)->{if(running){Long token=tokens.remove(p);rendered.accept(token==null?0:token);}},new Handler(Looper.getMainLooper()));
        codec.start();running=true;
    }
    boolean feed(Wire.Packet p)throws IOException{
        int index=codec.dequeueInputBuffer(0);if(index<0)return false;
        ByteBuffer b=codec.getInputBuffer(index);if(b==null||p.data.length>b.capacity())throw new IOException("Video frame exceeds decoder capacity");
        b.clear();b.put(p.data);long normalized=clock.next(p.pts);if(tokens.size()>128)tokens.clear();tokens.put(normalized,p.token());codec.queueInputBuffer(index,0,p.data.length,normalized,0);return true;
    }
    void drain(){MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        for(int count=0;count<12;count++){int index=codec.dequeueOutputBuffer(info,0);if(index>=0)codec.releaseOutputBuffer(index,true);
            else if(index==MediaCodec.INFO_TRY_AGAIN_LATER)break;}
    }
    @Override public void close(){running=false;tokens.clear();if(codec!=null){try{codec.stop();}catch(RuntimeException ignored){}try{codec.release();}catch(RuntimeException ignored){}codec=null;}}
}
