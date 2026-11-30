package com.yeye.lanhud;

public final class ResolutionChoice {
    public static final int LOW=0,ADAPTIVE=-2,HD=720,FHD=1080;
    public static final int[] PRESETS={LOW,ADAPTIVE,HD,FHD};
    public static int validate(int value){for(int p:PRESETS)if(value==p)return value;throw new IllegalArgumentException("请选择低延迟、自适应、标清或高清");}
    public static String label(int choice){validate(choice);return choice==LOW?"低延迟（原版）":choice==ADAPTIVE?"自适应":choice==HD?"标清（720p）":"高清（1080p）";}
    public static int[] candidates(int selected){validate(selected);if(selected==ADAPTIVE)throw new IllegalArgumentException("先确定自适应当前档位");return new int[]{selected};}
    public static CaptureSize size(int w,int h,int choice){
        validate(choice);if(w<=0||h<=0)throw new IllegalArgumentException("屏幕尺寸无效");
        CaptureSize s;
        if(choice==LOW||choice==ADAPTIVE)s=CaptureSize.fit(w,h,1280);
        else{double scale=Math.min(1d,(double)choice/Math.min(w,h));s=CaptureSize.exact(Math.max(2,(int)(w*scale)/2*2),Math.max(2,(int)(h*scale)/2*2));}
        if(s.width>3840||s.height>3840||(long)s.width*s.height>8294400)throw new IllegalArgumentException("画面超出编码上限，请选择低延迟");
        return s;
    }
    public static int bitrate(int edge){return edge>2560?12_000_000:edge>1920?8_000_000:edge>1280?6_000_000:edge>960?3_000_000:edge>640?1_500_000:750_000;}
    private ResolutionChoice(){}
}
