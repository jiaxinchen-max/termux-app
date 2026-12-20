package com.termux.ui.wine.artwork;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import com.termux.ui.R;

/** All gestures are local to the preview; they never reach the running game. */
public final class ArtworkCropView extends View {
    private final Bitmap image;
    private final ArtworkCropGeometry geometry;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector zoom;
    private final float cardAspect, density;
    private int mode, corner = -1, pointer = -1;
    private float lastX, lastY;
    private float[] restored;

    public ArtworkCropView(Context context, Bitmap image, float cardAspect) {
        super(context);
        this.image = image;
        this.cardAspect = cardAspect;
        density = getResources().getDisplayMetrics().density;
        geometry = new ArtworkCropGeometry(image.getWidth(), image.getHeight());
        setContentDescription(context.getString(R.string.game_cover_crop_gestures));
        setTooltipText(getContentDescription());
        setFocusable(true);
        zoom = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                geometry.zoom(detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
                invalidate();
                return true;
            }
        });
    }

    public int mode() { return mode; }
    public void restore(int mode, float[] sourceSelection) {
        this.mode = mode >= 0 && mode <= 2 ? mode : 0;
        restored = ArtworkCropGeometry.validSelection(sourceSelection) ? sourceSelection.clone() : null;
        if (getWidth() > 0) layoutGeometry(restored);
    }
    public void setMode(int mode) {
        float[] selection = mode == 2 && geometry.scale > 0 ? geometry.selection() : null;
        this.mode = mode;
        restored = selection;
        layoutGeometry(selection);
    }
    public void reset() { restored = null; layoutGeometry(null); }
    public float[] selection() { return geometry.scale > 0 ? geometry.selection() : restored; }
    public int[] pixels() { return geometry.pixels(); }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float[] selection = geometry.scale > 0 ? geometry.selection() : restored;
        layoutGeometry(selection);
    }

    private void layoutGeometry(float[] selection) {
        geometry.layout(getWidth(), getHeight(), mode == 0 ? cardAspect
            : mode == 1 ? image.getWidth()/(float)image.getHeight() : 0, selection);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(Color.BLACK);
        if (geometry.scale <= 0) return;
        paint.setColor(Color.WHITE);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawBitmap(image, null, new RectF(geometry.offsetX, geometry.offsetY,
            geometry.offsetX+image.getWidth()*geometry.scale,
            geometry.offsetY+image.getHeight()*geometry.scale), paint);
        float l=geometry.left, t=geometry.top, r=geometry.right, b=geometry.bottom;
        paint.setColor(0xb3000000);
        canvas.drawRect(0, 0, getWidth(), t, paint);
        canvas.drawRect(0, b, getWidth(), getHeight(), paint);
        canvas.drawRect(0, t, l, b, paint);
        canvas.drawRect(r, t, getWidth(), b, paint);
        paint.setColor(Color.WHITE);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2*density);
        canvas.drawRect(l, t, r, b, paint);
        paint.setStrokeWidth(density);
        paint.setColor(0x88ffffff);
        for (int i=1;i<3;i++) {
            canvas.drawLine(l+(r-l)*i/3, t, l+(r-l)*i/3, b, paint);
            canvas.drawLine(l, t+(b-t)*i/3, r, t+(b-t)*i/3, paint);
        }
        if (mode == 2) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(l,t,5*density,paint); canvas.drawCircle(r,t,5*density,paint);
            canvas.drawCircle(r,b,5*density,paint); canvas.drawCircle(l,b,5*density,paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled() || geometry.scale <= 0) return true;
        getParent().requestDisallowInterceptTouchEvent(true);
        zoom.onTouchEvent(event);
        int action=event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pointer=event.getPointerId(0);
            lastX=event.getX(); lastY=event.getY(); corner=-1;
            if (mode == 2) {
                float[] xs={geometry.left,geometry.right,geometry.right,geometry.left};
                float[] ys={geometry.top,geometry.top,geometry.bottom,geometry.bottom};
                for(int i=0;i<4;i++) if(Math.hypot(lastX-xs[i],lastY-ys[i]) < 28*density) {corner=i;break;}
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            int index=event.findPointerIndex(pointer);
            if(index>=0) {
                float x=event.getX(index), y=event.getY(index);
                if(event.getPointerCount()==1 && !zoom.isInProgress()) {
                    if(corner>=0) geometry.resizeCorner(corner,x,y,36*density);
                    else geometry.pan(x-lastX,y-lastY);
                    invalidate();
                }
                lastX=x; lastY=y;
            }
        } else if(action == MotionEvent.ACTION_POINTER_DOWN) corner=-1;
        else if(action == MotionEvent.ACTION_POINTER_UP && event.getPointerId(event.getActionIndex())==pointer) {
            int index=event.getActionIndex()==0?1:0;
            pointer=event.getPointerId(index); lastX=event.getX(index); lastY=event.getY(index);
        } else if(action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            pointer=-1;corner=-1;
            if(action == MotionEvent.ACTION_UP) performClick();
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
}
