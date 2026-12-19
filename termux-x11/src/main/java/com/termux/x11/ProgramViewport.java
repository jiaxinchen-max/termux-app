package com.termux.x11;

import android.graphics.Rect;

/** Fits an unchanged Wine client into the panel using the root's existing input transform. */
public final class ProgramViewport {
    private final int x, y, width, height, rootWidth, rootHeight;

    private ProgramViewport(int x, int y, int width, int height, int rootWidth, int rootHeight) {
        this.x=x; this.y=y; this.width=width; this.height=height;
        this.rootWidth=rootWidth; this.rootHeight=rootHeight;
    }

    public static ProgramViewport create(int x, int y, int width, int height, int rootWidth, int rootHeight) {
        if (rootWidth<=0 || rootHeight<=0 || rootWidth>32767 || rootHeight>32767
            || x<0 || y<0 || width<=0 || height<=0
            || width>rootWidth || height>rootHeight || x>rootWidth-width || y>rootHeight-height)
            return null;
        return new ProgramViewport(x,y,width,height,rootWidth,rootHeight);
    }

    public boolean matchesRoot(int width, int height) {
        return rootWidth==width && rootHeight==height;
    }

    public boolean sameGeometry(ProgramViewport other) {
        return other!=null && x==other.x && y==other.y && width==other.width && height==other.height
            && rootWidth==other.rootWidth && rootHeight==other.rootHeight;
    }

    /** Full-root viewport: clipping by the Surface scales the client without resizing its backbuffer. */
    public Rect fit(int left, int top, int availableWidth, int availableHeight, int currentRootWidth, int currentRootHeight) {
        return fit(left,top,availableWidth,availableHeight,currentRootWidth,currentRootHeight,100);
    }

    public Rect fit(int left, int top, int availableWidth, int availableHeight,
                    int currentRootWidth, int currentRootHeight, int zoomPercent) {
        if (currentRootWidth!=rootWidth || currentRootHeight!=rootHeight || availableWidth<=0 || availableHeight<=0)
            return null;
        double scale=Math.min((double)availableWidth/width,(double)availableHeight/height)
            * Math.max(100,Math.min(400,zoomPercent))/100d;
        int drawWidth=(int)Math.round(rootWidth*scale), drawHeight=(int)Math.round(rootHeight*scale);
        int originX=left+(int)Math.round((availableWidth-width*scale)/2-x*scale);
        int originY=top+(int)Math.round((availableHeight-height*scale)/2-y*scale);
        return new Rect(originX,originY,originX+drawWidth,originY+drawHeight);
    }
}
