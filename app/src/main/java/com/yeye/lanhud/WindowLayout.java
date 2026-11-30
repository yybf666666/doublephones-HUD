package com.yeye.lanhud;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Build;
import android.view.*;

final class WindowLayout {
    interface Listener {void apply(int left,int top,int right,int bottom);}
    static void edgeToEdge(Activity activity){
        Window window=activity.getWindow();
        if(Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(false);
        else window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }
    static void listen(View root,boolean keyboard,Listener listener){
        root.setOnApplyWindowInsetsListener((view,insets)->{
            int left,top,right,bottom;
            if(Build.VERSION.SDK_INT>=30){
                int types=WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout();if(keyboard)types|=WindowInsets.Type.ime();
                Insets safe=insets.getInsets(types);left=safe.left;top=safe.top;right=safe.right;bottom=safe.bottom;
            }else{
                left=insets.getSystemWindowInsetLeft();top=insets.getSystemWindowInsetTop();right=insets.getSystemWindowInsetRight();bottom=insets.getSystemWindowInsetBottom();
                if(Build.VERSION.SDK_INT>=28){DisplayCutout cutout=insets.getDisplayCutout();if(cutout!=null){left=Math.max(left,cutout.getSafeInsetLeft());top=Math.max(top,cutout.getSafeInsetTop());right=Math.max(right,cutout.getSafeInsetRight());bottom=Math.max(bottom,cutout.getSafeInsetBottom());}}
            }
            listener.apply(left,top,right,bottom);return insets;
        });
        root.requestApplyInsets();
    }
    private WindowLayout(){}
}
