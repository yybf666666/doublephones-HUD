package com.yeye.lanhud;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public class ReceiverActivity extends Activity implements TextureView.SurfaceTextureListener {
    private SurfaceTexture retainedTexture;
    private int safeLeft,safeTop,safeRight,safeBottom;
    private ScrollView controls;private RuntimeLocks runtimeLocks;private boolean controlsVisible=true;
    private final BroadcastReceiver screenOff=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){stop();}};
    private TextureView video;private ImageView heldImage;private Bitmap heldBitmap;private boolean copying;private long lastCopy;
    private final Runnable settleCopy=()->copyCurrentFrame();
    private TextView state,cover,diagnostics;private LinearLayout pairing;
    private String pairingCode;
    private ReceiverEngine engine;private boolean resumed,hud=true;
    private int sourceW=720,sourceH=1280,epoch;
    private String message="等待视频…";private Button transform;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable freshness=new Runnable(){public void run(){
        if(!resumed)return;
        ReceiveHealth.Mode mode=engine==null?ReceiveHealth.Mode.DISCONNECTED:engine.health.mode(SystemClock.elapsedRealtime());
        presentHealth(mode);
        main.postDelayed(this,250);
    }};
    void presentHealth(ReceiveHealth.Mode mode){
        boolean showVideo=(engine!=null&&engine.health.hasImage())||heldBitmap!=null;
        if(showVideo&&heldBitmap==null)copyCurrentFrame();
        boolean useHeld=showVideo&&mode!=ReceiveHealth.Mode.LIVE&&heldBitmap!=null;
        heldImage.setVisibility(useHeld?View.VISIBLE:View.GONE);
        cover.setVisibility(showVideo?View.GONE:View.VISIBLE);
        String description;
        if(mode==ReceiveHealth.Mode.HOLDING)description="已连接 · 保留当前画面";
        else if(mode==ReceiveHealth.Mode.LIVE)description="实时接收";
        else if(mode==ReceiveHealth.Mode.RECOVERING)description="正在恢复视频 · 保留当前画面";
        else if(mode==ReceiveHealth.Mode.CAPTURE_STALLED)description="采集暂时无响应 · 保留画面等待更新";
        else description=message;
        if(mode==ReceiveHealth.Mode.DISCONNECTED&&showVideo)description="信号未更新 · 保留画面等待重连";
        if(mode==ReceiveHealth.Mode.WAITING&&showVideo)description="等待新帧 · 保留当前画面";
        diagnostics.setText(engine==null?"":engine.lastIssue.isEmpty()?"保持模式：无静止时长限制":("最近异常："+engine.lastIssue));
        cover.setText(description);
        state.setText(showVideo?description+" · "+sourceW+"×"+sourceH+(hud?" · HUD 变换已启用":" · 原画对照"):description);
        pairing.setVisibility(showVideo?View.GONE:View.VISIBLE);
    }
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        runtimeLocks=new RuntimeLocks(this,false);
        if(saved!=null){controlsVisible=saved.getBoolean("controlsVisible",true);hud=saved.getBoolean("hud",true);}
        pairingCode=getIntent().getStringExtra("pairingCode");
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenOff,new IntentFilter(Intent.ACTION_SCREEN_OFF));
        FrameLayout root=new FrameLayout(this);root.setBackgroundColor(Color.BLACK);setContentView(root);
        video=new TextureView(this);video.setId(R.id.receiver_video);video.setOnClickListener(v->toggleControls());video.setSurfaceTextureListener(this);root.addView(video,new FrameLayout.LayoutParams(-1,-1));
        heldImage=new ImageView(this);heldImage.setId(R.id.receiver_held_image);heldImage.setScaleType(ImageView.ScaleType.FIT_CENTER);heldImage.setScaleY(hud?-1f:1f);heldImage.setOnClickListener(v->toggleControls());heldImage.setVisibility(View.GONE);root.addView(heldImage,new FrameLayout.LayoutParams(-1,-1));
        cover=new TextView(this);cover.setId(R.id.receiver_cover);cover.setOnClickListener(v->toggleControls());cover.setBackgroundColor(Color.BLACK);cover.setTextColor(Color.WHITE);cover.setTextSize(22);cover.setGravity(Gravity.CENTER);root.addView(cover,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout bar=new LinearLayout(this);bar.setOrientation(LinearLayout.VERTICAL);bar.setPadding(dp(12),dp(10),dp(12),dp(10));bar.setBackgroundColor(0xD0000000);
        LinearLayout resolutionRow=new LinearLayout(this);
        state=new TextView(this);state.setTextColor(Color.WHITE);state.setTextSize(15);resolutionRow.addView(state,new LinearLayout.LayoutParams(0,-2,1));
        Button hide=new Button(this);hide.setId(R.id.receiver_hide_controls);hide.setText(R.string.hide_controls);hide.setTextSize(14);hide.setMinHeight(dp(48));hide.setOnClickListener(v->setControlsVisible(false));resolutionRow.addView(hide,new LinearLayout.LayoutParams(-2,-2));bar.addView(resolutionRow);
        diagnostics=new TextView(this);diagnostics.setTextColor(Color.LTGRAY);diagnostics.setTextSize(12);bar.addView(diagnostics);
        pairing=new LinearLayout(this);pairing.setOrientation(LinearLayout.VERTICAL);
        LinearLayout buttons=new LinearLayout(this);
        transform=new Button(this);transform.setText(hud?"HUD 模式":"原画模式");transform.setTextSize(14);transform.setMinHeight(dp(48));transform.setContentDescription("切换 HUD 与原画模式");transform.setOnClickListener(v->{hud=!hud;transform.setText(hud?"HUD 模式":"原画模式");applyTransform();});buttons.addView(transform,new LinearLayout.LayoutParams(0,-2,1));
        Button exit=new Button(this);exit.setText("退出接收");exit.setTextSize(14);exit.setMinHeight(dp(48));exit.setOnClickListener(v->finish());buttons.addView(exit,new LinearLayout.LayoutParams(-2,-2));bar.addView(buttons);bar.addView(pairing);
        controls=new ScrollView(this);controls.setId(R.id.receiver_controls);controls.addView(bar);root.addView(controls,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
        WindowLayout.listen(root,false,(l,t,r,b)->{safeLeft=l;safeTop=t;safeRight=r;safeBottom=b;layoutControls(root,bar);});
        setControlsVisible(controlsVisible);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            layoutControls(root,bar);applyTransform();
        });
    }
    private void layoutControls(FrameLayout root,LinearLayout bar){
        int width=Math.min(dp(760),Math.max(1,root.getWidth()-safeLeft-safeRight-dp(16)));
        int height=Math.min(bar.getMeasuredHeight(),Math.max(1,root.getHeight()-safeTop-safeBottom-dp(24)));
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)controls.getLayoutParams();
        int left=safeLeft+dp(8),right=safeRight+dp(8),top=safeTop+dp(8);
        if(p.width!=width||(height>0&&p.height!=height)||p.leftMargin!=left||p.rightMargin!=right||p.topMargin!=top){
            p.width=width;if(height>0)p.height=height;p.leftMargin=left;p.rightMargin=right;p.topMargin=top;controls.setLayoutParams(p);
        }
    }
    private void setControlsVisible(boolean visible){controlsVisible=visible;if(controls!=null)controls.setVisibility(visible?View.VISIBLE:View.GONE);}
    private void toggleControls(){setControlsVisible(!controlsVisible);}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putBoolean("controlsVisible",controlsVisible);out.putBoolean("hud",hud);}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void start(){
        if(!resumed||engine!=null||!video.isAvailable())return;
        final int session=++epoch;message="准备接收…";cover.setVisibility(View.VISIBLE);pairing.removeAllViews();
        ReceiverEngine.Listener listener=new ReceiverEngine.Listener(){
            public void ready(List<String> codes){main.post(()->{if(epoch!=session)return;
                TextView label=new TextView(ReceiverActivity.this);label.setText(codes.isEmpty()?"请连接局域网 Wi-Fi 后退出重进":"本机配对码："+pairingCode+"\n发送端填写下方地址与相同配对码；点击可复制完整连接信息。");label.setTextColor(Color.WHITE);pairing.addView(label);
                for(String code:codes){Button button=new Button(ReceiverActivity.this);button.setText(code.substring(0,code.indexOf('#')));button.setTextSize(12);button.setAllCaps(false);button.setOnClickListener(v->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("HUD 连接码",code));Toast.makeText(ReceiverActivity.this,"连接码已复制，请仅提供给自己的发送端",Toast.LENGTH_SHORT).show();});pairing.addView(button);}
            });}
            public void status(String text){main.post(()->{if(epoch==session)message=text;});}
            public void format(int w,int h){main.post(()->{if(epoch==session){sourceW=w;sourceH=h;message="已连接，等待首帧…";applyTransform();}});}
        };
        engine=new ReceiverEngine(new Surface(video.getSurfaceTexture()),listener,pairingCode);engine.start();
    }
    private void applyTransform(){if(heldImage!=null)heldImage.setScaleY(hud?-1f:1f);if(video.getWidth()>0&&video.getHeight()>0){Matrix m=new Matrix();m.setValues(HudGeometry.matrix(sourceW,sourceH,video.getWidth(),video.getHeight(),hud));video.setTransform(m);}}
    void retainFrame(Bitmap bitmap){heldBitmap=bitmap;heldImage.setImageBitmap(bitmap);}
    void clearRetainedFrame(){if(heldImage!=null){heldImage.setImageDrawable(null);heldImage.setVisibility(View.GONE);}heldBitmap=null;}
    private void stop(){epoch++;main.removeCallbacks(settleCopy);clearRetainedFrame();if(engine!=null){engine.stop();engine=null;}if(cover!=null)cover.setVisibility(View.VISIBLE);if(retainedTexture!=null){retainedTexture.release();retainedTexture=null;}}
    private void immersive(){
        if(Build.VERSION.SDK_INT>=30){WindowInsetsController c=getWindow().getInsetsController();if(c!=null){c.hide(WindowInsets.Type.systemBars());c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);}}
        else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)immersive();}
    @Override protected void onResume(){super.onResume();runtimeLocks.acquire();immersive();resumed=true;getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);start();main.post(freshness);}
    @Override protected void onPause(){resumed=false;main.removeCallbacks(freshness);getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);super.onPause();}
    @Override protected void onStop(){stop();runtimeLocks.close();super.onStop();}
    @Override protected void onDestroy(){stop();runtimeLocks.close();unregisterReceiver(screenOff);super.onDestroy();}
    @Override public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){
        if(retainedTexture!=null){SurfaceTexture saved=retainedTexture;retainedTexture=null;video.setSurfaceTexture(saved);}
        applyTransform();start();
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){applyTransform();}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture t){
        if(engine!=null&&!isFinishing()){retainedTexture=t;message="正在调整接收画面，连接保持中…";return false;}
        stop();return true;
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture t){
        if(engine==null||!engine.health.hasImage())return;
        if(heldBitmap==null||SystemClock.elapsedRealtime()-lastCopy>1500)copyCurrentFrame();
        main.removeCallbacks(settleCopy);main.postDelayed(settleCopy,200);
    }
    private void copyCurrentFrame(){
        if(copying||!resumed||engine==null||!engine.health.hasImage()||!video.isAvailable())return;
        long now=SystemClock.elapsedRealtime();
        if(lastCopy>0&&now-lastCopy<1000){main.removeCallbacks(settleCopy);main.postDelayed(settleCopy,1000-(now-lastCopy));return;}
        ReceiveHealth.Mode signal=engine.health.mode(now);
        if(signal!=ReceiveHealth.Mode.LIVE&&signal!=ReceiveHealth.Mode.HOLDING)return;
        copying=true;int token=epoch;lastCopy=now;
        Bitmap target;
        try{target=Bitmap.createBitmap(Math.max(16,sourceW),Math.max(16,sourceH),Bitmap.Config.ARGB_8888);}
        catch(OutOfMemoryError e){copying=false;return;}
        Surface source=new Surface(video.getSurfaceTexture());
        try{PixelCopy.request(source,target,result->{
            copying=false;source.release();
            if(result==PixelCopy.SUCCESS&&token==epoch&&resumed){retainFrame(target);}
            else target.recycle();
        },main);}catch(RuntimeException e){copying=false;source.release();target.recycle();}
    }
}
