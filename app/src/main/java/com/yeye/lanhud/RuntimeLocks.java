package com.yeye.lanhud;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.PowerManager;

final class RuntimeLocks implements AutoCloseable {
    private final Context context;private final boolean cpu;
    private PowerManager.WakeLock wake;private WifiManager.WifiLock wifi;
    RuntimeLocks(Context c,boolean keepCpu){context=c.getApplicationContext();cpu=keepCpu;}
    @android.annotation.SuppressLint("WakelockTimeout")
    void acquire(){
        try{
            if(cpu&&wake==null){wake=context.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"LanHUD:stream");wake.setReferenceCounted(false);wake.acquire();}
            if(wifi==null){WifiManager manager=context.getSystemService(WifiManager.class);if(manager!=null){wifi=manager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"LanHUD:video");wifi.setReferenceCounted(false);wifi.acquire();}}
        }catch(RuntimeException e){android.util.Log.w("LanHUD","Optional streaming power lock unavailable",e);}
    }
    @Override public void close(){if(wake!=null){if(wake.isHeld())wake.release();wake=null;}if(wifi!=null){if(wifi.isHeld())wifi.release();wifi=null;}}
}
