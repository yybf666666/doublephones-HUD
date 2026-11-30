package com.yeye.lanhud;

public final class CaptureSize {
    public final int width,height;
    private CaptureSize(int w,int h){width=w;height=h;}
    public static CaptureSize exact(int w,int h){if(w<=0||h<=0)throw new IllegalArgumentException("Invalid capture size");return new CaptureSize(w,h);}
    public static CaptureSize fit(int w,int h,int max){
        if(w<=0||h<=0||max<16)throw new IllegalArgumentException("Invalid capture size");
        double scale=Math.min(1d,(double)max/Math.max(w,h));
        return new CaptureSize(Math.max(16,(int)(w*scale)/16*16),Math.max(16,(int)(h*scale)/16*16));
    }
    @Override public boolean equals(Object other){if(!(other instanceof CaptureSize))return false;CaptureSize s=(CaptureSize)other;return width==s.width&&height==s.height;}
    @Override public int hashCode(){return width*31+height;}
}
