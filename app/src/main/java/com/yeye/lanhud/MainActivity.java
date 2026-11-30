package com.yeye.lanhud;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

public class MainActivity extends Activity {
    private static final int INK=0xFF172A32,MUTED=0xFF526771,ACCENT=0xFF087F72;
    private Spinner resolution;private TextView resolutionPreview;private int pendingEdge;
    private EditText code,address,receiveCode;private TextView status,backgroundState;private String pending;
    private LinearLayout roles,receiveCard,sendCard;private ScrollView scroll;private LinearLayout content;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable update=new Runnable(){public void run(){
        if(status!=null){String value=SenderService.status+(SenderService.lastIssue.isEmpty()?"":"\n最近异常："+SenderService.lastIssue);if(!value.contentEquals(status.getText()))status.setText(value);}
        main.postDelayed(this,500);
    }};

    @Override public void onCreate(Bundle state){
        super.onCreate(state);WindowLayout.edgeToEdge(this);
        scroll=new ScrollView(this);scroll.setId(R.id.home_scroll);scroll.setFillViewport(true);scroll.setClipToPadding(false);scroll.setBackgroundColor(0xFFF2F5F7);
        FrameLayout center=new FrameLayout(this);scroll.addView(center,new ScrollView.LayoutParams(-1,-2));
        content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
        center.addView(content,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));setContentView(scroll);
        WindowLayout.listen(scroll,true,(l,t,r,b)->{scroll.setPadding(l+dp(16),t+dp(20),r+dp(16),b+dp(24));arrange();});
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->arrange());

        TextView title=text(content,"双机实时 HUD",30,INK);title.setTypeface(null,Typeface.BOLD);if(Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
        text(content,"同一局域网 · 一台发送，一台接收",15,MUTED);
        roles=new LinearLayout(this);roles.setOrientation(LinearLayout.VERTICAL);content.addView(roles,new LinearLayout.LayoutParams(-1,-2));
        receiveCard=card(roles,"接收画面");
        text(receiveCard,"在显示画面的手机上使用",14,MUTED);
        receiveCode=field(receiveCard,"本机配对码","6～32 位字母、数字、_ 或 -",R.id.receive_code);
        receiveCode.setText(getSharedPreferences("pairing",0).getString("receiveCode",Pairing.random()));
        button(receiveCard,"开始接收",true,()->{
            if(SenderService.active){toast("请先停止本机发送");return;}
            try{String custom=Pairing.validate(receiveCode.getText().toString());getSharedPreferences("pairing",0).edit().putString("receiveCode",custom).apply();
                startActivity(new Intent(this,ReceiverActivity.class).putExtra("pairingCode",custom));
            }catch(IllegalArgumentException e){toast(e.getMessage());}
        });
        text(receiveCard,"默认使用 HUD 方向；点击接收画面可隐藏或恢复控制栏。",14,MUTED);

        sendCard=card(roles,"发送屏幕");
        text(sendCard,"在操作相册、导航等应用的手机上使用",14,MUTED);
        address=field(sendCard,"接收端地址","例如 192.168.1.8:43210",R.id.send_address);
        code=field(sendCard,"接收端配对码","与接收端填写相同的配对码",R.id.send_code);
        if(state!=null){code.setText(state.getString("code",""));address.setText(state.getString("address",""));receiveCode.setText(state.getString("receiveCode",receiveCode.getText().toString()));pending=state.getString("pending");}
        button(sendCard,"粘贴连接信息",false,()->{
            ClipboardManager clipboard=getSystemService(ClipboardManager.class);ClipData clip=clipboard.getPrimaryClip();
            if(clip==null||clip.getItemCount()==0){toast("剪贴板没有连接信息");return;}
            try{Endpoint e=Endpoint.parse(clip.getItemAt(0).coerceToText(this).toString());address.setText(String.format(java.util.Locale.ROOT,"%s:%d",e.host,e.port));code.setText(e.pairingCode);}
            catch(IllegalArgumentException e){toast("请复制接收端的完整连接信息，或分别填写地址与配对码");}
        });
        TextView qualityLabel=text(sendCard,"发送画质",15,INK);
        resolution=new Spinner(this);resolution.setId(R.id.resolution_choice);resolution.setMinimumHeight(dp(52));qualityLabel.setLabelFor(resolution.getId());
        ArrayAdapter<String> choices=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,new String[]{"低延迟 · 原版","自适应","标清 · 720p","高清 · 1080p"});
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);resolution.setAdapter(choices);sendCard.addView(resolution,new LinearLayout.LayoutParams(-1,-2));
        resolutionPreview=text(sendCard,"",14,MUTED);
        SharedPreferences stream=getSharedPreferences("stream",0);int saved=stream.getInt("edge",ResolutionChoice.ADAPTIVE),index=1;
        if(stream.getInt("qualitySchema",0)<2){saved=saved==720||saved==1080?saved:ResolutionChoice.ADAPTIVE;stream.edit().putInt("edge",saved).putInt("qualitySchema",2).apply();}
        for(int i=0;i<ResolutionChoice.PRESETS.length;i++)if(saved==ResolutionChoice.PRESETS[i])index=i;
        if(state!=null){int restored=state.getInt("resolutionIndex",index);if(restored>=0&&restored<ResolutionChoice.PRESETS.length)index=restored;pendingEdge=state.getInt("pendingEdge",ResolutionChoice.ADAPTIVE);}
        resolution.setSelection(index);resolution.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> a,View v,int position,long id){previewResolution();}public void onNothingSelected(AdapterView<?> a){}});
        button(sendCard,"应用画质",false,()->{
            int choice=selectedEdge();saveResolution(choice);
            if(SenderService.active){startService(new Intent(this,SenderService.class).setAction("resolution").putExtra("maxEdge",choice));toast("正在应用；不支持时尝试恢复此前画质");}
            else toast("画质已保存");
        });
        button(sendCard,"授权并开始发送",true,this::send);
        button(sendCard,"返回桌面",false,()->{try{startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME));}catch(ActivityNotFoundException e){toast("请使用手机的返回桌面手势");}});
        button(sendCard,"停止发送",false,()->stopService(new Intent(this,SenderService.class)));
        TextView stateLabel=text(sendCard,"发送状态",14,MUTED);
        status=text(sendCard,SenderService.status,15,INK);stateLabel.setLabelFor(status.getId());status.setTextIsSelectable(true);
        previewResolution();

        LinearLayout helpCard=card(content,"使用与设置");
        Button help=button(helpCard,"展开使用说明与后台设置",false,()->{});
        LinearLayout details=new LinearLayout(this);details.setOrientation(LinearLayout.VERTICAL);details.setVisibility(View.GONE);helpCard.addView(details,new LinearLayout.LayoutParams(-1,-2));
        help.setOnClickListener(v->{boolean open=details.getVisibility()!=View.VISIBLE;details.setVisibility(open?View.VISIBLE:View.GONE);help.setText(open?"收起使用说明与后台设置":"展开使用说明与后台设置");});
        text(details,"发送后直接打开目标应用。保持手机解锁；锁屏或系统停止共享后需要重新授权。仅传画面，声音仍由发送手机播放。",14,MUTED);
        text(details,"画面静止时保留连接和最后画面。若后台发送异常，可检查本应用的电池与后台活动设置。不同品牌入口不同。",14,MUTED);
        backgroundState=text(details,"",14,MUTED);
        button(details,"本应用设置",false,()->openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))));
        button(details,"系统电池优化",false,()->openSettings(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        if(Build.VERSION.SDK_INT>=33)button(details,"允许共享状态通知",false,()->requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},3));
        text(details,"支持 Android 8.0 及以上；录屏与画质取决于系统和硬件。受保护内容可能黑屏。请停车后连接和校准。",14,MUTED);
        TextView author=text(content,getString(R.string.author_credit),14,MUTED);author.setId(R.id.author_credit);author.setGravity(Gravity.CENTER);author.setPadding(0,dp(24),0,dp(8));
        arrange();
    }

    private void arrange(){
        if(scroll==null||content==null)return;int available=scroll.getWidth()-scroll.getPaddingLeft()-scroll.getPaddingRight();if(available<=0)return;
        int width=Math.min(available,dp(760));FrameLayout.LayoutParams cp=(FrameLayout.LayoutParams)content.getLayoutParams();if(cp.width!=width){cp.width=width;content.setLayoutParams(cp);}
        if(roles==null)return;boolean wide=width/getResources().getDisplayMetrics().density/Math.max(1f,getResources().getConfiguration().fontScale)>=680;
        int orientation=wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL;if(roles.getOrientation()!=orientation)roles.setOrientation(orientation);
        setCardLayout(receiveCard,wide,0);setCardLayout(sendCard,wide,wide?dp(16):0);
    }
    private void setCardLayout(View card,boolean wide,int gap){
        if(card==null)return;LinearLayout.LayoutParams old=(LinearLayout.LayoutParams)card.getLayoutParams();int width=wide?0:-1;float weight=wide?1:0;
        if(old.width!=width||old.weight!=weight||old.getMarginStart()!=gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(width,-2,weight);p.topMargin=dp(16);p.setMarginStart(gap);card.setLayoutParams(p);}
    }
    private LinearLayout card(LinearLayout parent,String title){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(18),dp(16),dp(18),dp(14));card.setBackground(shape(Color.WHITE,0xFFDFE6EA));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(16);parent.addView(card,p);
        TextView label=text(card,title,21,INK);label.setTypeface(null,Typeface.BOLD);if(Build.VERSION.SDK_INT>=28)label.setAccessibilityHeading(true);return card;
    }
    private GradientDrawable shape(int fill,int stroke){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(16));d.setStroke(dp(1),stroke);return d;}
    private TextView text(LinearLayout parent,String value,int size,int color){TextView v=new TextView(this);v.setId(View.generateViewId());v.setText(value);v.setTextColor(color);v.setTextSize(size);v.setPadding(0,dp(5),0,dp(7));parent.addView(v,new LinearLayout.LayoutParams(-1,-2));return v;}
    private EditText field(LinearLayout parent,String label,String hint,int id){
        TextView name=text(parent,label,15,INK);EditText v=new EditText(this);v.setId(id);name.setLabelFor(id);v.setSingleLine(true);v.setTextColor(INK);v.setHintTextColor(MUTED);v.setTextSize(16);v.setHint(hint);v.setMinimumHeight(dp(52));
        v.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);v.setImeOptions(EditorInfo.IME_ACTION_NEXT|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        parent.addView(v,new LinearLayout.LayoutParams(-1,-2));return v;
    }
    private Button button(LinearLayout parent,String value,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(value);b.setTextSize(15);b.setAllCaps(false);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setTextColor(primary?Color.WHITE:ACCENT);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary?ACCENT:0xFFE5F3F0));b.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(6);parent.addView(b,p);return b;
    }
    private int selectedEdge(){int index=resolution.getSelectedItemPosition();return ResolutionChoice.PRESETS[index<0?1:index];}
    private void saveResolution(int choice){getSharedPreferences("stream",0).edit().putInt("edge",choice).putInt("qualitySchema",2).apply();}
    private void previewResolution(){
        if(resolution==null||resolutionPreview==null)return;
        try{int choice=selectedEdge();Point size=new Point();getSystemService(WindowManager.class).getDefaultDisplay().getRealSize(size);CaptureSize encoded=ResolutionChoice.size(size.x,size.y,choice);
            String note=choice==ResolutionChoice.ADAPTIVE?"从低延迟起步，按显示反馈自动升降。":choice==ResolutionChoice.LOW?"沿用原版最长边 1280 上限。":"按短边计算，保持屏幕比例。";
            resolutionPreview.setText(String.format(java.util.Locale.ROOT,"预计起始 %d×%d\n%s",encoded.width,encoded.height,note));
        }catch(IllegalArgumentException e){resolutionPreview.setText(e.getMessage());}
    }
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);previewResolution();arrange();scroll.requestApplyInsets();}
    private void openSettings(Intent intent){try{startActivity(intent);}catch(RuntimeException e){toast("请在手机设置中打开本应用的电池／后台运行管理");}}
    private void refreshBackgroundState(){
        if(backgroundState==null)return;boolean unrestricted=getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        backgroundState.setText(unrestricted?"标准电池优化已豁免；品牌后台限制需另外检查。":"标准电池优化已启用；长时发送可检查后台活动权限。");
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void send(){
        if(SenderService.active){toast("正在发送，请先停止后重新连接");return;}
        try{pendingEdge=selectedEdge();saveResolution(pendingEdge);}catch(IllegalArgumentException e){toast(e.getMessage());return;}
        pending=address.getText().toString().trim()+"#"+code.getText().toString().trim();try{Endpoint.parse(pending);}catch(IllegalArgumentException e){toast(e.getMessage());return;}
        try{MediaProjectionManager manager=getSystemService(MediaProjectionManager.class);
            Intent request=Build.VERSION.SDK_INT>=34?manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()):manager.createScreenCaptureIntent();startActivityForResult(request,100);
        }catch(RuntimeException e){toast("无法请求屏幕共享授权");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request!=100)return;if(result!=RESULT_OK||data==null){toast("已取消屏幕共享");return;}
        if(pending==null||SenderService.active){toast("状态已改变，请重新开始");return;}
        try{startForegroundService(new Intent(this,SenderService.class).putExtra("endpoint",pending).putExtra("result",result).putExtra("token",data).putExtra("maxEdge",pendingEdge));toast("连接中；成功后可返回桌面打开目标应用");}
        catch(RuntimeException e){toast("系统未允许共享服务启动");}
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("code",code.getText().toString());out.putString("address",address.getText().toString());out.putString("receiveCode",receiveCode.getText().toString());out.putString("pending",pending);out.putInt("pendingEdge",pendingEdge);out.putInt("resolutionIndex",resolution.getSelectedItemPosition());}
    @Override protected void onResume(){super.onResume();refreshBackgroundState();main.post(update);}
    @Override protected void onPause(){main.removeCallbacks(update);super.onPause();}
}
