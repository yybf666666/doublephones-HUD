package com.yeye.lanhud;

import android.media.*;
import android.os.Build;
import android.view.Surface;
import java.io.IOException;

final class ScreenEncoder implements AutoCloseable {
    static final class UnavailableException extends IOException { UnavailableException(int selected,Throwable cause){super("设备不支持所选的 "+ResolutionChoice.label(selected)+"，请选择较低分辨率",cause);} }
    final MediaCodec codec;final Surface surface;final int width,height;
    private ScreenEncoder(MediaCodec c,Surface s,int w,int h){codec=c;surface=s;width=w;height=h;}
    static ScreenEncoder open(int sourceWidth,int sourceHeight,int selected) throws IOException {
        Exception last=null;
        for(int max:ResolutionChoice.candidates(selected)){
            CaptureSize size=ResolutionChoice.size(sourceWidth,sourceHeight,max);
            for(boolean tuned:new boolean[]{true,false}){
                MediaCodec codec=null;Surface surface=null;
                try{
                    MediaFormat format=MediaFormat.createVideoFormat("video/avc",size.width,size.height);
                    format.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                    format.setInteger(MediaFormat.KEY_BIT_RATE,ResolutionChoice.bitrate(Math.max(size.width,size.height)));
                    format.setInteger(MediaFormat.KEY_FRAME_RATE,30);format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
                    format.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER,100_000);
                    if(tuned){
                        format.setInteger(MediaFormat.KEY_PROFILE,MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
                        if(Build.VERSION.SDK_INT>=29)format.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);
                    }
                    String name=new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format);
                    if(name==null)continue;
                    codec=MediaCodec.createByCodecName(name);codec.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
                    surface=codec.createInputSurface();codec.start();
                    return new ScreenEncoder(codec,surface,size.width,size.height);
                }catch(IOException|RuntimeException e){last=e;
                    if(codec!=null){try{codec.release();}catch(RuntimeException ignored){}}
                    if(surface!=null)surface.release();
                }
            }
        }
        throw new UnavailableException(selected,last);
    }
    @Override public void close(){try{codec.stop();}catch(RuntimeException ignored){}try{codec.release();}finally{surface.release();}}
}
