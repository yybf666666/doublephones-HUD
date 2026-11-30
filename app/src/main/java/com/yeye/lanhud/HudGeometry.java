package com.yeye.lanhud;

/** View-space affine transform: aspect fit, then 180 degrees, then horizontal reflection. */
public final class HudGeometry {
    public static float[] matrix(int sw,int sh,int vw,int vh,boolean hud) {
        if(sw<=0||sh<=0||vw<=0||vh<=0)throw new IllegalArgumentException("Invalid size");
        float scale=Math.min((float)vw/sw,(float)vh/sh);
        float sx=scale*sw/vw,sy=scale*sh/vh;
        // R180 = [-1,0;0,-1], H = [-1,0;0,1], H*R180 = [1,0;0,-1].
        if(hud)sy=-sy;
        return new float[]{sx,0,vw*(1-sx)/2,0,sy,vh*(1-sy)/2,0,0,1};
    }
    private HudGeometry() {}
}
