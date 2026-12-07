package com.termux.x11;

/** Instance-local drawing rectangle. The Surface stays the size of the visible pane. */
public final class EmbeddedViewport {
    public int sourceWidth = 640, sourceHeight = 480;
    public int width, height, offsetX, offsetY;
    public boolean fit;

    public void resize(int width, int height) {
        this.width = Math.max(0, width); this.height = Math.max(0, height); clamp();
    }
    public void source(int width, int height) {
        if (width < 1 || height < 1) throw new IllegalArgumentException("Invalid source size");
        sourceWidth = width; sourceHeight = height; clamp();
    }
    public int drawWidth() { return Math.max(1, Math.round(sourceWidth * scale())); }
    public int drawHeight() { return Math.max(1, Math.round(sourceHeight * scale())); }
    public float scale() { return fit && width > 0 && height > 0 ? Math.min(width / (float)sourceWidth, height / (float)sourceHeight) : 1f; }
    public int maxX() { return Math.max(0, drawWidth() - width); }
    public int maxY() { return Math.max(0, drawHeight() - height); }
    public int left() { return maxX() == 0 ? (width - drawWidth()) / 2 : -offsetX; }
    public int top() { return maxY() == 0 ? (height - drawHeight()) / 2 : -offsetY; }
    public void scroll(int x, int y) { offsetX = x; offsetY = y; clamp(); }
    private void clamp() { offsetX = Math.max(0, Math.min(maxX(), offsetX)); offsetY = Math.max(0, Math.min(maxY(), offsetY)); }
}
