package com.yeye.lanhud;

import android.app.*;
import android.graphics.*;
import android.content.Intent;
import android.view.View;
import android.os.Bundle;

/** Uses Android Matrix/Canvas to verify the identical matrix passed to TextureView. */
public class HudDeviceTest extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle status=new Bundle();status.putString("id","HudDeviceTest");status.putString("class",getClass().getName());
        status.putString("test","rotate180AndTapControls");status.putInt("numtests",1);status.putInt("current",1);sendStatus(1,status);
        Throwable[] failure=new Throwable[1];runOnMainSync(()->{try{render();}catch(Throwable e){failure[0]=e;}});
        if(failure[0]==null)try{controls();}catch(Throwable e){failure[0]=e;}
        Bundle result=new Bundle();
        if(failure[0]==null){sendStatus(0,status);result.putString("stream","OK (1 test)\n");}
        else{status.putString("stack",android.util.Log.getStackTraceString(failure[0]));sendStatus(-2,status);result.putString("stream","FAILURES!!!\n"+status.getString("stack"));}
        finish(Activity.RESULT_OK,result);
    }
    private void controls(){
        Activity activity=startActivitySync(new Intent(getTargetContext(),ReceiverActivity.class).putExtra("pairingCode","TestHUD2026").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            waitForIdleSync();Throwable[] error=new Throwable[1];
            runOnMainSync(()->{try{
                View bar=activity.findViewById(R.id.receiver_controls),hide=activity.findViewById(R.id.receiver_hide_controls);
                View video=activity.findViewById(R.id.receiver_video),cover=activity.findViewById(R.id.receiver_cover);
                ReceiverActivity receiver=(ReceiverActivity)activity;
                receiver.retainFrame(Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888));
                receiver.presentHealth(ReceiveHealth.Mode.HOLDING);
                if(cover.getVisibility()!=View.GONE)throw new AssertionError("static frame remains visible");
                receiver.presentHealth(ReceiveHealth.Mode.DISCONNECTED);
                if(cover.getVisibility()!=View.GONE||activity.findViewById(R.id.receiver_held_image).getVisibility()!=View.VISIBLE)throw new AssertionError("hold mode retains memory image after real disconnect");
                receiver.presentHealth(ReceiveHealth.Mode.LIVE);
                if(cover.getVisibility()!=View.GONE)throw new AssertionError("motion resumes without mask");
                activity.findViewById(R.id.receiver_held_image).performClick();
                if(bar.getVisibility()!=View.GONE)throw new AssertionError("retained image tap hides bar");
                activity.findViewById(R.id.receiver_held_image).performClick();
                if(bar.getVisibility()!=View.VISIBLE)throw new AssertionError("controls visible initially");
                hide.performClick();if(bar.getVisibility()!=View.GONE)throw new AssertionError("inline button hides entire bar");
                video.performClick();if(bar.getVisibility()!=View.VISIBLE)throw new AssertionError("video tap restores controls");
                video.performClick();if(bar.getVisibility()!=View.GONE)throw new AssertionError("video tap hides controls");
                cover.performClick();if(bar.getVisibility()!=View.VISIBLE)throw new AssertionError("paused screen tap restores controls");
            }catch(Throwable e){error[0]=e;}});
            if(error[0]!=null)throw new AssertionError(error[0]);
        }finally{runOnMainSync(activity::finish);}
    }
    private void render(){
        Bitmap source=Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888),output=Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888);
        try{
            Canvas draw=new Canvas(source);Paint p=new Paint();
            p.setColor(Color.RED);draw.drawRect(0,0,50,50,p);p.setColor(Color.GREEN);draw.drawRect(50,0,100,50,p);
            p.setColor(Color.BLUE);draw.drawRect(0,50,50,100,p);p.setColor(Color.YELLOW);draw.drawRect(50,50,100,100,p);
            Matrix transform=new Matrix();transform.setValues(HudGeometry.matrix(100,100,100,100,true));Canvas canvas=new Canvas(output);canvas.concat(transform);canvas.drawBitmap(source,0,0,p);
            if(output.getPixel(10,10)!=Color.BLUE||output.getPixel(90,10)!=Color.YELLOW||output.getPixel(10,90)!=Color.RED||output.getPixel(90,90)!=Color.GREEN)
                throw new AssertionError("R180 then H must map TL<-BL, TR<-BR, BL<-TL, BR<-TR");
        }finally{source.recycle();output.recycle();}
    }
}
