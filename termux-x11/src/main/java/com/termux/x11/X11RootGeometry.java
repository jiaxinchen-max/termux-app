package com.termux.x11;

/** Native X11 root coordinates, independent of every host presentation transform. */
public final class X11RootGeometry {
    public final int width, height;
    public final long generation;
    public X11RootGeometry(int width, int height, long generation) {
        if (width < 1 || height < 1 || generation < 1) throw new IllegalStateException("X11 root is not ready");
        this.width=width; this.height=height; this.generation=generation;
    }
    public boolean same(X11RootGeometry other) {
        return other!=null && width==other.width && height==other.height && generation==other.generation;
    }
    public float[] point(int x,int y,int imageWidth,int imageHeight) {
        if(imageWidth<1||imageHeight<1||x<0||y<0||x>=imageWidth||y>=imageHeight)
            throw new IllegalArgumentException("坐标超出截图范围");
        // Floor using integer arithmetic, including large roots and secondary JPEG downsampling.
        return new float[]{(int)(((2L*x+1)*width)/(2L*imageWidth)),
                           (int)(((2L*y+1)*height)/(2L*imageHeight))};
    }
}
