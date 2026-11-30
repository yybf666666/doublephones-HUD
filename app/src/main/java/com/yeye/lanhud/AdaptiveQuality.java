package com.yeye.lanhud;

public final class AdaptiveQuality {
    private static final int[] LEVELS={ResolutionChoice.LOW,ResolutionChoice.HD,ResolutionChoice.FHD};
    private int level,ceiling=2,highSamples,lowSamples;private long lastChange=-1,lowSince=-1,lastSample=-1;
    private double average=-1;private boolean waiting,frozen;
    public synchronized void reset(long now){level=0;ceiling=2;highSamples=0;lowSamples=0;lastChange=now;lowSince=-1;lastSample=-1;average=-1;waiting=false;frozen=false;}
    public synchronized int current(){return LEVELS[level];}
    public synchronized long averageMillis(){return average<0?-1:Math.round(average);}
    public synchronized boolean waiting(){return waiting;}
    public synchronized void sample(long millis,long now,boolean lowerBound){
        if(millis<0||millis>60000)return;
        if(lastSample>=0&&now-lastSample>3000){highSamples=0;lowSamples=0;lowSince=-1;average=-1;}
        lastSample=now;waiting=lowerBound;
        average=average<0?millis:average*0.7+millis*0.3;
        if(frozen)return;
        if(lastChange<0)lastChange=now;
        if(average>=300||lowerBound){
            highSamples++;lowSamples=0;lowSince=-1;
            if(level>0&&highSamples>=3&&now-lastChange>=5000){level--;changed(now);}
        }else if(average<=120&&!lowerBound){
            highSamples=0;if(lowSince<0)lowSince=now;lowSamples++;
            if(level<ceiling&&lowSamples>=20&&now-lowSince>=8000&&now-lastChange>=15000){level++;changed(now);}
        }else{highSamples=0;lowSamples=0;lowSince=-1;}
    }
    private void changed(long now){lastChange=now;highSamples=0;lowSamples=0;lowSince=-1;average=-1;}
    public synchronized void applied(long now){lastChange=now;highSamples=0;lowSamples=0;lowSince=-1;average=-1;}
    public synchronized void reject(int quality,int actual,long now){
        int failed=0,existing=0;for(int i=0;i<LEVELS.length;i++){if(LEVELS[i]==quality)failed=i;if(LEVELS[i]==actual)existing=i;}
        if(failed>existing)ceiling=Math.min(ceiling,failed-1);else frozen=true;
        level=existing;changed(now);
    }
}
