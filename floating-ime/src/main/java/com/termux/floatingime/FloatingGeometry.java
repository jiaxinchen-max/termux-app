package com.termux.floatingime;

/** Pure layout geometry. Stored positions describe the remaining travel, not screen pixels. */
final class FloatingGeometry {
    static final class Box {
        final int x,y,width,height;
        Box(int x,int y,int width,int height) { this.x=x;this.y=y;this.width=width;this.height=height; }
    }
    static float clamp(float n,float low,float high) {
        if(Float.isNaN(n)||Float.isInfinite(n)) return low;
        return Math.max(low,Math.min(high,n));
    }
    static Box place(int left,int top,int width,int height,float density,boolean floating,boolean collapsed,
                     float x,float y,float widthRatio,float heightRatio) {
        return place(left,top,width,height,density,floating,collapsed,x,y,widthRatio,heightRatio,
            Math.round(260*density),Math.round(212*density));
    }
    static Box place(int left,int top,int width,int height,float density,boolean floating,boolean collapsed,
                     float x,float y,float widthRatio,float heightRatio,int preferredHeight,int minimumHeight) {
        width=Math.max(1,width);height=Math.max(1,height);
        int w=floating?Math.round(width*clamp(widthRatio,.40f,1f)):width;
        int h=heightRatio>0?Math.round(height*clamp(heightRatio,.1f,.95f)):preferredHeight;
        w=Math.min(width,Math.max(Math.min(width,Math.round(240*density)),w));
        h=Math.min(height,Math.max(Math.min(height,Math.max(1,minimumHeight)),h));
        if(collapsed) { w=Math.min(w,Math.round(292*density));h=Math.min(height,Math.round(40*density)); }
        int px=left+(floating?Math.round((width-w)*clamp(x,0,1)):0);
        int py=top+(floating?Math.round((height-h)*clamp(y,0,1)):height-h);
        return new Box(px,py,w,h);
    }
    static float fraction(float position,int start,int travel) {
        return travel<=0?0:clamp((position-start)/travel,0,1);
    }
}
