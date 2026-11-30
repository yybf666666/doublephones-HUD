package com.yeye.lanhud;

public final class Endpoint {
    public final String host;public final int port;public final String pairingCode;
    Endpoint(String h,int p,String code) { host=h;port=p;pairingCode=code; }
    public byte[] secret() throws java.security.GeneralSecurityException { return Pairing.derive(pairingCode); }
    public static String code(String host,int port,String pairingCode) { return host+":"+port+"#"+Pairing.validate(pairingCode); }
    public static Endpoint parse(String text) {
        String[] pair=(text==null?"":text.trim()).split("#",-1);
        if(pair.length!=2)throw new IllegalArgumentException("请填写接收端地址和相同的自定义配对码");
        String[] address=pair[0].split(":",-1);
        if(address.length!=2||!local(address[0]))throw new IllegalArgumentException("接收端地址需为局域网 IPv4:端口");
        int port;
        try { port=Integer.parseInt(address[1]); }
        catch(NumberFormatException e) { throw new IllegalArgumentException("端口格式不正确"); }
        if(port<1024||port>65535)throw new IllegalArgumentException("端口需在 1024～65535 之间");
        return new Endpoint(address[0],port,Pairing.validate(pair[1]));
    }
    public static boolean local(String ip) {
        String[] parts=ip.split("\\.",-1);if(parts.length!=4)return false;int[] n=new int[4];
        try { for(int i=0;i<4;i++){if(!parts[i].matches("[0-9]{1,3}"))return false;n[i]=Integer.parseInt(parts[i]);if(n[i]>255)return false;} }
        catch(NumberFormatException e){return false;}
        return n[0]==10 || n[0]==192&&n[1]==168 || n[0]==172&&n[1]>=16&&n[1]<=31 || n[0]==169&&n[1]==254;
    }
    private Endpoint() { throw new AssertionError(); }
}
