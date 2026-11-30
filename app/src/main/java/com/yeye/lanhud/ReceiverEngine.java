package com.yeye.lanhud;

import android.os.SystemClock;
import android.view.Surface;
import java.io.*;
import java.net.*;
import java.util.*;

final class ReceiverEngine {
    interface Listener { void ready(List<String> codes);void status(String text);void format(int width,int height); }
    private final Surface surface;private final Listener listener;
    private final String pairingCode;
    private volatile boolean running=true;
    private volatile ServerSocket server;private volatile Socket client;
    private volatile int generation;
    volatile long lastRendered;
    final ReceiveHealth health=new ReceiveHealth();
    volatile String lastIssue="";
    private Thread worker;
    ReceiverEngine(Surface s,Listener l,String code){surface=s;listener=l;pairingCode=Pairing.validate(code);}
    void start(){worker=new Thread(this::listen,"HUD-receiver");worker.start();}
    void stop(){running=false;generation++;lastRendered=0;health.clear();closeClient();ServerSocket s=server;if(s!=null)try{s.close();}catch(IOException ignored){}}
    private void closeClient(){Socket c=client;if(c!=null)try{c.close();}catch(IOException ignored){}}
    private void listen(){
        try{
            byte[] secret=Pairing.derive(pairingCode);
            ServerSocket listening=new ServerSocket();server=listening;listening.setReuseAddress(true);listening.bind(new InetSocketAddress(0));
            if(!running)return;
            List<String> codes=addresses(listening.getLocalPort());listener.ready(codes);
            if(codes.isEmpty())listener.status("未找到局域网 IPv4，请连接 Wi-Fi 后退出重进");
            else listener.status("等待发送端连接");
            while(running){
                Socket incoming=listening.accept();client=incoming;
                if(!running){closeClient();break;}
                VideoPlayer player=null;RenderFeedback feedback=null;boolean authenticated=false;String phase="配对";int session=++generation;lastRendered=0;
                try{
                    incoming.setTcpNoDelay(true);incoming.setKeepAlive(true);incoming.setReceiveBufferSize(262144);incoming.setSoTimeout(8000);
                    if(!Endpoint.local(incoming.getInetAddress().getHostAddress()))throw new IOException("LAN peers only");
                    listener.status("正在验证配对…");Wire.Session channel=Wire.accept(incoming,secret);authenticated=true;phase="接收视频";
                    health.connected(SystemClock.elapsedRealtime());incoming.setSoTimeout(1000);listener.status("已配对，等待视频…");
                    RenderFeedback returnChannel=new RenderFeedback(channel);feedback=returnChannel;
                    player=new VideoPlayer(surface,new VideoPlayer.Listener(){
                        public void rendered(long token){if(running&&generation==session){returnChannel.offer(token);lastRendered=SystemClock.elapsedRealtime();health.rendered(lastRendered);}}
                        public void recovering(){if(running&&generation==session){health.recovering();listener.status("正在恢复视频，连接保持中…");}}
                    });
                    while(running){
                        Wire.Packet packet=channel.readHolding(()->running);
                        if(packet.kind==Wire.CONFIG){if(player.configure(packet)){lastRendered=0;health.reconfigure();listener.format(packet.width,packet.height);}}
                        else if(packet.kind==Wire.FRAME){health.video(SystemClock.elapsedRealtime());player.offer(packet);}
                        else if(packet.kind==Wire.CAPTURE_STATE)health.heartbeat(packet.flags==1,SystemClock.elapsedRealtime());
                    }
                }catch(Exception e){
                    android.util.Log.e("LanHUD","Receiver failed at "+phase,e);
                    lastIssue=phase+" / "+e.getClass().getSimpleName()+" / "+String.valueOf(e.getMessage());
                    if(running){
                        if(e instanceof java.security.GeneralSecurityException)listener.status(authenticated?"视频数据校验失败，请重新连接":"配对码不一致或协议不兼容，请核对两端版本和配对码");
                        else if(e instanceof SocketTimeoutException)listener.status(authenticated?"网络暂时无响应，等待发送端自动重连…":"配对响应超时，请重新发送");
                        else if(phase.equals("配置视频解码器")||e instanceof RuntimeException||"Decoder failed".equals(e.getMessage())||"Decoder backlog".equals(e.getMessage()))listener.status("连接已建立，但视频解码失败（"+e.getClass().getSimpleName()+"），请重新发送");
                        else listener.status("连接暂时中断，等待发送端自动重连…");
                    }
                }
                finally{generation++;lastRendered=0;health.disconnected();if(feedback!=null)feedback.close();if(player!=null)player.close();closeClient();client=null;}
                if(running)try{Thread.sleep(200);}catch(InterruptedException e){Thread.currentThread().interrupt();break;}
            }
        }catch(IOException|java.security.GeneralSecurityException e){if(running)listener.status("接收已停止，请退出本页后重试");}
        finally{running=false;closeClient();ServerSocket ending=server;if(ending!=null)try{ending.close();}catch(IOException ignored){}surface.release();}
    }
    private List<String> addresses(int port) throws SocketException {
        List<String> primary=new ArrayList<>(),other=new ArrayList<>();
        Enumeration<NetworkInterface> interfaces=NetworkInterface.getNetworkInterfaces();
        while(interfaces!=null&&interfaces.hasMoreElements()){
            NetworkInterface network=interfaces.nextElement();if(!network.isUp()||network.isLoopback())continue;
            Enumeration<InetAddress> addresses=network.getInetAddresses();
            while(addresses.hasMoreElements()){
                InetAddress address=addresses.nextElement();String ip=address.getHostAddress();
                if(address instanceof Inet4Address&&Endpoint.local(ip)){
                    String code=Endpoint.code(ip,port,pairingCode);
                    if(network.getName().startsWith("wlan")||network.getName().startsWith("wifi")||network.getName().startsWith("ap"))primary.add(code);else other.add(code);
                }
            }
        }
        if(primary.isEmpty())primary.addAll(other);return primary;
    }
}
