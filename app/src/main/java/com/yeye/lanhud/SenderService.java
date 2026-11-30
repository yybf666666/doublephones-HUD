package com.yeye.lanhud;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.Point;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.view.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

public class SenderService extends Service {
    public static volatile boolean active;
    public static volatile String status="尚未发送";
    public static volatile String lastIssue="";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicBoolean running=new AtomicBoolean(false);
    private volatile StreamTransport transport;
    private RuntimeLocks runtimeLocks;
    private final AtomicBoolean keyRequested=new AtomicBoolean();
    private volatile String problem;
    private Thread worker;
    private MediaProjection projection;
    private boolean registered;
    private final AdaptiveQuality adaptive=new AdaptiveQuality();
    private volatile int wantedEdge;
    private volatile Point wantedSize;
    private volatile long resizeAfter;
    private DisplayManager displays;
    private final DisplayManager.DisplayListener displayListener=new DisplayManager.DisplayListener(){
        public void onDisplayAdded(int id){}
        public void onDisplayRemoved(int id){}
        public void onDisplayChanged(int id){if(id==Display.DEFAULT_DISPLAY&&Build.VERSION.SDK_INT<34)refreshSize();}
    };
    private void resizeTo(int w,int h){
        if(w<=0||h<=0)return;
        Point old=wantedSize;if(old!=null&&old.x==w&&old.y==h)return;
        resizeAfter=SystemClock.elapsedRealtime()+250;wantedSize=new Point(w,h);
    }
    private void refreshSize(){Point size=new Point();getSystemService(WindowManager.class).getDefaultDisplay().getRealSize(size);resizeTo(size.x,size.y);}

    private final MediaProjection.Callback callback=new MediaProjection.Callback(){
        @Override public void onStop(){halt("系统已结束屏幕共享");}
        @Override public void onCapturedContentResize(int width,int height){resizeTo(width,height);}
    };
    private final BroadcastReceiver lock=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){halt("屏幕已关闭，发送停止");}};
    @Override public void onCreate(){
        super.onCreate();runtimeLocks=new RuntimeLocks(this,true);runtimeLocks.acquire();displays=getSystemService(DisplayManager.class);displays.registerDisplayListener(displayListener,main);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(lock,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(lock,new IntentFilter(Intent.ACTION_SCREEN_OFF));registered=true;
    }
    private Notification notification(String text){
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("send","屏幕发送",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,SenderService.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,"send").setSmallIcon(R.drawable.ic_hud).setContentTitle("双机实时 HUD · 正在共享屏幕")
                .setContentText(text).setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"停止发送",stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent!=null&&"stop".equals(intent.getAction())){halt("已停止发送");stopSelf();return START_NOT_STICKY;}
        if(intent!=null&&"resolution".equals(intent.getAction())){
            try{selectQuality(intent.getIntExtra("maxEdge",ResolutionChoice.ADAPTIVE));}catch(IllegalArgumentException e){lastIssue=e.getMessage();}
            if(!active)stopSelf();return START_NOT_STICKY;
        }
        if(active){return START_NOT_STICKY;}
        active=true;running.set(true);lastIssue="";status="正在连接接收端…";
        try{
            if(Build.VERSION.SDK_INT>=29)startForeground(10,notification("准备连接接收端"),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            else startForeground(10,notification("准备连接接收端"));
            if(intent==null)throw new IllegalArgumentException("请重新授权");
            selectQuality(intent.getIntExtra("maxEdge",ResolutionChoice.ADAPTIVE));
            Endpoint endpoint=Endpoint.parse(intent.getStringExtra("endpoint"));
            Intent token=Build.VERSION.SDK_INT>=33?intent.getParcelableExtra("token",Intent.class):intent.getParcelableExtra("token");
            if(token==null)throw new IllegalArgumentException("录屏授权无效");
            projection=getSystemService(MediaProjectionManager.class).getMediaProjection(intent.getIntExtra("result",0),token);
            projection.registerCallback(callback,main);
            Point size=new Point();getSystemService(WindowManager.class).getDefaultDisplay().getRealSize(size);
            wantedSize=size;
            worker=new Thread(()->stream(endpoint),"HUD-encoder");worker.start();
        }catch(RuntimeException e){problem="无法开始共享："+e.getClass().getSimpleName();halt(problem);active=false;stopSelf();}
        return START_NOT_STICKY;
    }
    private void selectQuality(int selected){ResolutionChoice.validate(selected);if(selected==ResolutionChoice.ADAPTIVE&&wantedEdge!=selected)adaptive.reset(SystemClock.elapsedRealtime());wantedEdge=selected;}
    private int effectiveQuality(int selected){return selected==ResolutionChoice.ADAPTIVE?adaptive.current():selected;}
    private static void requestKeyframe(MediaCodec encoder){
        try{Bundle request=new Bundle();request.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME,0);encoder.setParameters(request);}
        catch(RuntimeException e){android.util.Log.w("LanHUD","Optional keyframe request deferred",e);}
    }
    private static byte[] bytes(ByteBuffer b){if(b==null)return new byte[0];ByteBuffer copy=b.duplicate();byte[] a=new byte[copy.remaining()];copy.get(a);return a;}
    private void stream(Endpoint endpoint){
        ScreenEncoder encoding=null;VirtualDisplay display=null;
        try{
            transport=new StreamTransport(endpoint,endpoint.secret(),new StreamTransport.Listener(){
                public void state(String message){if(running.get()){status=message;if(transport!=null&&!transport.lastIssue().isEmpty())lastIssue=transport.lastIssue();main.post(()->{if(running.get())getSystemService(NotificationManager.class).notify(10,notification(message));});}}
                public void keyframe(){keyRequested.set(true);}
                public void fatal(String message){halt(message);}
                public void feedback(long millis){if(wantedEdge==ResolutionChoice.ADAPTIVE)adaptive.sample(millis,SystemClock.elapsedRealtime(),false);}
            });transport.start();
            Point size=wantedSize;int appliedSelection=wantedEdge,appliedEdge=effectiveQuality(appliedSelection);encoding=ScreenEncoder.open(size.x,size.y,appliedEdge);
            int sourceWidth=size.x,sourceHeight=size.y;
            MediaCodec encoder=encoding.codec;
            if(!running.get())return;
            display=projection.createVirtualDisplay("HUD screen sender",encoding.width,encoding.height,getResources().getDisplayMetrics().densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,encoding.surface,null,main);
            status="屏幕采集已启动 · 等待接收端配对／连接";
            main.post(()->{if(running.get())getSystemService(NotificationManager.class).notify(10,notification("屏幕正在发送到接收端；点击可返回停止"));});
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();long syncAt=0,lastOutput=SystemClock.elapsedRealtime(),idleSyncAt=0,feedbackPoll=0,qualityStatus=0;
            while(running.get()){
                transport.captureTick();
                long idleNow=SystemClock.elapsedRealtime();
                if(idleNow-lastOutput>1500&&idleNow-idleSyncAt>2000){keyRequested.set(true);idleSyncAt=idleNow;}
                if(wantedEdge==ResolutionChoice.ADAPTIVE&&idleNow-feedbackPoll>=500){
                    long lowerBound=transport.waitingFeedbackMillis();if(lowerBound>=1200)adaptive.sample(Math.min(lowerBound,60000),idleNow,true);feedbackPoll=idleNow;
                }
                Point next=wantedSize;int selection=wantedEdge,requested=effectiveQuality(selection);
                if(next!=null&&(next.x!=sourceWidth||next.y!=sourceHeight||selection!=appliedSelection||requested!=appliedEdge)&&SystemClock.elapsedRealtime()>=resizeAfter){
                    int previousQuality=appliedEdge,previousSelection=appliedSelection,previousWidth=sourceWidth,previousHeight=sourceHeight;
                    display.setSurface(null);encoding.close();encoding=null;
                    try{encoding=ScreenEncoder.open(next.x,next.y,requested);appliedEdge=requested;appliedSelection=selection;lastIssue="";}
                    catch(Exception error){
                        lastIssue=error.getMessage();
                        encoding=ScreenEncoder.open(previousWidth,previousHeight,previousQuality);appliedEdge=previousQuality;appliedSelection=previousSelection;
                        if(selection==ResolutionChoice.ADAPTIVE)adaptive.reject(requested,previousQuality,idleNow);else if(wantedEdge==selection)wantedEdge=previousSelection;
                    }
                    encoder=encoding.codec;display.resize(encoding.width,encoding.height,getResources().getDisplayMetrics().densityDpi);display.setSurface(encoding.surface);
                    sourceWidth=next.x;sourceHeight=next.y;syncAt=0;
                    if(selection==ResolutionChoice.ADAPTIVE)adaptive.applied(idleNow);
                }
                if(transport.connected()&&idleNow-qualityStatus>=1000){
                    long lag=adaptive.averageMillis();String measured=lag<0?"等待呈现反馈":adaptive.waiting()?"呈现反馈积压":"显示反馈 "+lag+"ms";
                    status=(wantedEdge==ResolutionChoice.ADAPTIVE?"自适应 · ":"")+ResolutionChoice.label(appliedEdge)+" · "+encoding.width+"×"+encoding.height+(wantedEdge==ResolutionChoice.ADAPTIVE?" · "+measured:"");qualityStatus=idleNow;
                }
                if(keyRequested.get()&&SystemClock.elapsedRealtime()-syncAt>500){requestKeyframe(encoder);keyRequested.set(false);syncAt=SystemClock.elapsedRealtime();}
                int index=encoder.dequeueOutputBuffer(info,10000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat f=encoder.getOutputFormat();
                    transport.configure(Wire.Packet.config(encoding.width,encoding.height,bytes(f.getByteBuffer("csd-0")),bytes(f.getByteBuffer("csd-1"))));
                }else if(index>=0){
                    try{
                        if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                            lastOutput=SystemClock.elapsedRealtime();
                            ByteBuffer b=encoder.getOutputBuffer(index);if(b==null)throw new IllegalStateException("没有视频数据");
                            b.position(info.offset);b.limit(info.offset+info.size);byte[] data=bytes(b);
                            boolean keyframe=(info.flags&MediaCodec.BUFFER_FLAG_KEY_FRAME)!=0;
                            if(!transport.offer(Wire.Packet.frame(info.presentationTimeUs,info.flags,data)))keyRequested.set(true);
                            if(keyRequested.get()&&SystemClock.elapsedRealtime()-syncAt>500){
                                requestKeyframe(encoder);keyRequested.set(false);syncAt=SystemClock.elapsedRealtime();
                            }
                        }
                    }finally{encoder.releaseOutputBuffer(index,false);}
                }
            }
        }catch(Exception e){android.util.Log.e("LanHUD","Sender pipeline failed",e);if(running.get()){lastIssue=e.getClass().getSimpleName()+" / "+String.valueOf(e.getMessage());problem="发送已结束："+friendly(e);}}
        finally{
            running.set(false);if(transport!=null)transport.close();
            if(display!=null)display.release();
            if(encoding!=null)encoding.close();
            MediaProjection mp=projection;projection=null;if(mp!=null){mp.unregisterCallback(callback);mp.stop();}
            status=problem!=null?problem:"发送已结束";active=false;main.post(this::stopSelf);
        }
    }
    private static String friendly(Exception e){
        if(e instanceof IllegalArgumentException)return e.getMessage();
        if(e instanceof ScreenEncoder.UnavailableException)return e.getMessage();
        if(e instanceof MediaCodec.CodecException)return "视频编码器失败："+((MediaCodec.CodecException)e).getDiagnosticInfo();
        if(e instanceof java.security.GeneralSecurityException)return "配对失败，请核对连接码";
        if(e instanceof java.net.ConnectException||e instanceof java.net.SocketTimeoutException)return "无法连接，请检查同一局域网、连接码与路由器设备隔离";
        if(e instanceof java.io.IOException)return "网络已断开";
        return "录屏或编解码器不可用（"+e.getClass().getSimpleName()+"）";
    }
    private void halt(String message){problem=message;status=message;running.set(false);if(transport!=null)transport.close();if(worker==null)stopSelf();}
    @Override public void onConfigurationChanged(android.content.res.Configuration c){super.onConfigurationChanged(c);if(active)refreshSize();}
    @Override public void onDestroy(){
        halt(problem!=null?problem:"已停止发送");main.removeCallbacksAndMessages(null);
        if(worker==null){MediaProjection mp=projection;projection=null;if(mp!=null){mp.unregisterCallback(callback);mp.stop();}active=false;}
        runtimeLocks.close();displays.unregisterDisplayListener(displayListener);if(registered)unregisterReceiver(lock);stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
