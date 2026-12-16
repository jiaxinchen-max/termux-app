package com.termux.x11;

/** Immutable geometry of the actual render Surface, independent of the encoded image size. */
public final class X11FrameGeometry {
    public final int width, height, sourceWidth, sourceHeight, left, top, drawWidth, drawHeight;
    public final long revision;
    public X11FrameGeometry(int width, int height, int sourceWidth, int sourceHeight,
                            int left, int top, int drawWidth, int drawHeight, long revision) {
        this.width=width;this.height=height;this.sourceWidth=sourceWidth;this.sourceHeight=sourceHeight;
        this.left=left;this.top=top;this.drawWidth=drawWidth;this.drawHeight=drawHeight;this.revision=revision;
        if(width<1||height<1||sourceWidth<1||sourceHeight<1||drawWidth<1||drawHeight<1)
            throw new IllegalStateException("X11 geometry is not ready");
    }
    public boolean same(X11FrameGeometry other) {
        return other!=null&&revision==other.revision&&width==other.width&&height==other.height
            &&sourceWidth==other.sourceWidth&&sourceHeight==other.sourceHeight&&left==other.left&&top==other.top
            &&drawWidth==other.drawWidth&&drawHeight==other.drawHeight;
    }
    /** Reject letterbox pixels rather than silently clicking a different control. */
    public float[] point(int x,int y,int imageWidth,int imageHeight) {
        if(imageWidth<1||imageHeight<1||x<0||y<0||x>=imageWidth||y>=imageHeight)
            throw new IllegalArgumentException("坐标超出截图范围");
        double sx=x*(double)width/imageWidth,sy=y*(double)height/imageHeight;
        if(sx<left||sy<top||sx>=left+(double)drawWidth||sy>=top+(double)drawHeight)
            throw new IllegalArgumentException("坐标位于图形内容外的黑边，请重新选择");
        return new float[]{(float)((sx-left)*sourceWidth/drawWidth),(float)((sy-top)*sourceHeight/drawHeight)};
    }
}
