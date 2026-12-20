package com.termux.ui.wine.artwork;

/** Source-pixel crop geometry, independent of Android and renderer/screen resolution. */
public final class ArtworkCropGeometry {
    public final int imageWidth, imageHeight;
    public float left, top, right, bottom, scale, offsetX, offsetY;
    private float viewWidth, viewHeight, aspect;

    public ArtworkCropGeometry(int width, int height) {
        if (width < 1 || height < 1) throw new IllegalArgumentException("Invalid image size");
        imageWidth = width;
        imageHeight = height;
    }

    public void layout(float width, float height, float ratio, float[] selection) {
        if (width <= 0 || height <= 0 || !Float.isFinite(ratio) || ratio < 0) return;
        viewWidth = width;
        viewHeight = height;
        aspect = ratio;
        float actual = ratio > 0 ? ratio : validSelection(selection)
            ? (selection[2] - selection[0]) * imageWidth /
                Math.max(0.0001f, (selection[3] - selection[1]) * imageHeight)
            : imageWidth / (float) imageHeight;
        float fw = width * .82f, fh = fw / actual;
        if (fh > height * .82f) { fh = height * .82f; fw = fh * actual; }
        left = (width - fw) / 2;
        right = left + fw;
        top = (height - fh) / 2;
        bottom = top + fh;
        scale = minimumScale();
        float cx = imageWidth / 2f, cy = imageHeight / 2f;
        if (validSelection(selection)) {
            scale = Math.max(scale, Math.min((right-left) / ((selection[2]-selection[0])*imageWidth),
                (bottom-top) / ((selection[3]-selection[1])*imageHeight)));
            cx = (selection[0] + selection[2]) * imageWidth / 2;
            cy = (selection[1] + selection[3]) * imageHeight / 2;
        }
        offsetX = (left + right) / 2 - cx * scale;
        offsetY = (top + bottom) / 2 - cy * scale;
        clamp();
    }

    public void pan(float dx, float dy) {
        offsetX += dx;
        offsetY += dy;
        clamp();
    }

    public void zoom(float factor, float focusX, float focusY) {
        if (!Float.isFinite(factor) || factor <= 0) return;
        float previous = scale;
        scale = Math.max(minimumScale(), Math.min(minimumScale() * 16, scale * factor));
        offsetX = focusX - (focusX - offsetX) * scale / previous;
        offsetY = focusY - (focusY - offsetY) * scale / previous;
        clamp();
    }

    /** Free mode corners: 0 top-left, 1 top-right, 2 bottom-right, 3 bottom-left. */
    public void resizeCorner(int corner, float x, float y, float minSize) {
        if (aspect != 0) return;
        float minX = Math.max(0, offsetX), maxX = Math.min(viewWidth, offsetX + imageWidth * scale);
        float minY = Math.max(0, offsetY), maxY = Math.min(viewHeight, offsetY + imageHeight * scale);
        minSize = Math.min(minSize, Math.min(right-left, bottom-top));
        if (corner == 0 || corner == 3) left = Math.max(minX, Math.min(right-minSize, x));
        else right = Math.min(maxX, Math.max(left+minSize, x));
        if (corner < 2) top = Math.max(minY, Math.min(bottom-minSize, y));
        else bottom = Math.min(maxY, Math.max(top+minSize, y));
        clamp();
    }

    public float[] selection() {
        return new float[] {unit((left-offsetX)/scale/imageWidth), unit((top-offsetY)/scale/imageHeight),
            unit((right-offsetX)/scale/imageWidth), unit((bottom-offsetY)/scale/imageHeight)};
    }

    /** Half-open [left, top, right, bottom] source rectangle; always non-empty. */
    public int[] pixels() {
        float[] s = selection();
        int l = Math.max(0, Math.min(imageWidth-1, (int)Math.floor(s[0]*imageWidth + .001f)));
        int t = Math.max(0, Math.min(imageHeight-1, (int)Math.floor(s[1]*imageHeight + .001f)));
        int r = Math.max(l+1, Math.min(imageWidth, (int)Math.ceil(s[2]*imageWidth - .001f)));
        int b = Math.max(t+1, Math.min(imageHeight, (int)Math.ceil(s[3]*imageHeight - .001f)));
        return new int[] {l, t, r, b};
    }

    public static boolean validSelection(float[] s) {
        if (s == null || s.length != 4) return false;
        for (float n : s) if (!Float.isFinite(n) || n < 0 || n > 1) return false;
        return s[2] > s[0] && s[3] > s[1];
    }

    private float minimumScale() {
        return Math.max((right-left)/imageWidth, (bottom-top)/imageHeight);
    }
    private void clamp() {
        offsetX = Math.max(right-imageWidth*scale, Math.min(left, offsetX));
        offsetY = Math.max(bottom-imageHeight*scale, Math.min(top, offsetY));
    }
    private static float unit(float value) { return Math.max(0, Math.min(1, value)); }
}
