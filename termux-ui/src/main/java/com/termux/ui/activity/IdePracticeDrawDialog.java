package com.termux.ui.activity;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.*;
import android.view.animation.LinearInterpolator;
import android.widget.*;
import androidx.core.content.ContextCompat;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.graphics.ColorUtils;
import com.google.android.material.button.MaterialButton;
import com.termux.ui.R;
import com.termux.ui.ide.IdePracticeHistory;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/** A short, disposable brainstorming animation. Selection is fixed before any visual shuffling. */
@androidx.annotation.RequiresApi(26)
final class IdePracticeDrawDialog extends Dialog {
    private final List<IdePracticeHistory.Problem> pool;
    private IdePracticeHistory.Problem winner;
    private int winnerIndex, animationHeight;
    private final Consumer<IdePracticeHistory.Problem> selected, open;
    private final int surface, ink, accent;
    private BrainView brain;
    private TextView result;
    private MaterialButton start;
    private boolean finished, opened;
    private final Runnable beginAnimation = () -> { if (isShowing() && !finished) brain.start(this::finishDraw); };

    IdePracticeDrawDialog(Context context, List<IdePracticeHistory.Problem> candidates, int index,
            Consumer<IdePracticeHistory.Problem> selected, Consumer<IdePracticeHistory.Problem> open) {
        super(context);
        if (candidates.isEmpty() || index < 0 || index >= candidates.size()) throw new IllegalArgumentException("Empty draw pool");
        pool = new ArrayList<>(candidates); winnerIndex = index; winner = pool.get(index);
        this.selected = selected; this.open = open;
        surface = ColorUtils.compositeColors(color(context, R.color.local_games_surface_high), color(context, R.color.local_games_background));
        ink = color(context, R.color.local_games_on_surface);
        accent = color(context, R.color.local_games_primary_text);
        if (context instanceof Activity) setOwnerActivity((Activity) context);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); requestWindowFeature(Window.FEATURE_NO_TITLE);
        Context context = getOwnerActivity() == null ? getContext() : getOwnerActivity();
        LinearLayout body = new LinearLayout(context); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(12), dp(20), dp(18));
        GradientDrawable background = new GradientDrawable(); background.setColor(surface); background.setCornerRadius(context.getResources().getDimension(R.dimen.ui_corner_radius_practice));
        body.setBackground(background); body.setId(R.id.ide_practice_draw_dialog);
        LinearLayout header = new LinearLayout(context); header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(context, 16, ink); title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setText(R.string.ide_practice_spin); header.addView(title, new LinearLayout.LayoutParams(0, dp(40), 1)); title.setGravity(Gravity.CENTER_VERTICAL);
        Button close = IdeWorkspaceToolbar.iconButton(context, android.R.string.cancel, R.drawable.ide_ic_close);
        close.setBackgroundColor(Color.TRANSPARENT); close.setOnClickListener(v -> dismiss());
        header.addView(close, new LinearLayout.LayoutParams(dp(36), dp(40)));
        body.addView(header);
        brain = new BrainView(context); brain.setId(R.id.ide_practice_brain);
        int available = context.getResources().getDisplayMetrics().heightPixels;
        animationHeight = Math.min(dp(264), Math.max(dp(140), available / 3));
        body.addView(brain, new LinearLayout.LayoutParams(-1, animationHeight));
        String drawHelp = context.getString(R.string.ide_practice_pool, pool.size());
        TooltipCompat.setTooltipText(title, drawHelp);
        TooltipCompat.setTooltipText(brain, drawHelp + "\n" + context.getString(R.string.ide_practice_redraw_help));
        describeBrain(context.getString(R.string.ide_practice_brain_thinking));
        brain.setOnClickListener(v -> redraw());
        result = text(context, 20, ink); result.setId(R.id.ide_practice_draw_result);
        result.setGravity(Gravity.CENTER); result.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        result.setMaxLines(2); result.setEllipsize(TextUtils.TruncateAt.END); result.setVisibility(View.GONE);
        body.addView(result, new LinearLayout.LayoutParams(-1, dp(64)));
        start = new MaterialButton(context); start.setId(R.id.ide_practice_draw_start);
        start.setText(R.string.ide_practice_start); start.setAllCaps(false); start.setCornerRadius(context.getResources().getDimensionPixelSize(R.dimen.ui_corner_radius_practice_action));
        start.setBackgroundTintList(ColorStateList.valueOf(accent));
        start.setTextColor(color(context, R.color.local_games_on_primary)); start.setEnabled(false); start.setVisibility(View.GONE);
        TooltipCompat.setTooltipText(start, context.getString(R.string.ide_practice_start_help));
        TooltipCompat.setTooltipText(result, context.getString(R.string.ide_practice_brain_chosen));
        start.setOnClickListener(v -> {
            if (!finished || opened) return;
            opened = true; dismiss(); open.accept(winner);
        });
        LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(-1, dp(48)); button.topMargin = dp(14); body.addView(start, button);
        ScrollView scroll = new ScrollView(context); scroll.setFillViewport(false); scroll.addView(body);
        setContentView(scroll); setCanceledOnTouchOutside(false);
        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes = window.getAttributes(); attributes.dimAmount = .5f; window.setAttributes(attributes);
        }
    }
    @Override protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) window.setLayout(Math.min(dp(376), getContext().getResources().getDisplayMetrics().widthPixels - dp(32)), -2);
        if (!finished) brain.post(beginAnimation);
    }
    private void redraw() {
        if (!isShowing() || opened) return;
        brain.removeCallbacks(beginAnimation); brain.stop(); result.animate().cancel();
        if (pool.size() > 1) {
            int next = ThreadLocalRandom.current().nextInt(pool.size() - 1);
            winnerIndex = next >= winnerIndex ? next + 1 : next;
        }
        winner = pool.get(winnerIndex); finished = false;
        result.setVisibility(View.GONE); result.setText(""); result.setTag(null);
        start.setEnabled(false); start.setVisibility(View.GONE);
        ViewGroup.LayoutParams size = brain.getLayoutParams(); size.height = animationHeight; brain.setLayoutParams(size);
        describeBrain(getContext().getString(R.string.ide_practice_brain_thinking));
        brain.post(beginAnimation);
    }
    private void describeBrain(String status) {
        brain.setContentDescription(status + ". " + getContext().getString(R.string.ide_practice_redraw_help));
    }
    private void finishDraw() {
        if (finished || !isShowing()) return;
        finished = true;
        ViewGroup.LayoutParams brainSize = brain.getLayoutParams();
        brainSize.height = Math.min(brainSize.height, dp(174)); brain.setLayoutParams(brainSize);
        describeBrain(winner.id + ". " + winner.title);
        result.setText(winner.id + ". " + winner.title); result.setTag(winner.id); result.setVisibility(View.VISIBLE);
        result.setAlpha(0); result.setScaleX(.94f); result.setScaleY(.94f);
        result.animate().alpha(1).scaleX(1).scaleY(1).setDuration(240).start();
        start.setVisibility(View.VISIBLE); start.setEnabled(true);
        result.announceForAccessibility(result.getText()); selected.accept(winner);
    }
    @Override protected void onStop() {
        if (brain != null) { brain.removeCallbacks(beginAnimation); brain.stop(); }
        if (result != null) result.animate().cancel();
        super.onStop();
    }
    private TextView text(Context context, int size, int color) {
        TextView view = new TextView(context); view.setTextSize(size); view.setTextColor(color); return view;
    }
    private int dp(float n) { return Math.round(n * getContext().getResources().getDisplayMetrics().density); }
    private static int color(Context context, int id) { return ContextCompat.getColor(context, id); }

    private final class BrainView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path outline = new Path(), folds = new Path();
        private final String[] chips = new String[32];
        private ValueAnimator animator;
        private float phase;
        BrainView(Context context) {
            super(context); setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            // Rounded hemispheres and continuous folds remain crisp at any density.
            outline.moveTo(80,24); outline.cubicTo(68,9,46,14,40,29); outline.cubicTo(24,25,10,37,14,52);
            outline.cubicTo(1,61,3,82,16,90); outline.cubicTo(9,108,24,124,43,119);
            outline.cubicTo(48,135,69,137,80,121); outline.cubicTo(91,136,111,135,118,120);
            outline.cubicTo(137,124,151,108,144,91); outline.cubicTo(158,84,159,64,146,54);
            outline.cubicTo(152,37,136,23,121,29); outline.cubicTo(112,12,92,9,80,24); outline.close();
            folds.moveTo(80,27); folds.cubicTo(74,43,86,49,79,65); folds.cubicTo(73,82,86,97,80,121);
            folds.moveTo(42,30); folds.cubicTo(36,44,48,53,60,46); folds.cubicTo(73,40,70,31,66,27);
            folds.moveTo(17,53); folds.cubicTo(34,46,46,60,34,73); folds.cubicTo(28,83,18,78,16,74);
            folds.moveTo(43,53); folds.cubicTo(57,56,63,70,53,81); folds.cubicTo(41,92,28,84,30,100);
            folds.moveTo(44,117); folds.cubicTo(44,104,57,109,61,99); folds.cubicTo(68,88,62,80,56,79);
            folds.moveTo(121,30); folds.cubicTo(127,43,116,53,104,47); folds.cubicTo(92,41,93,31,97,27);
            folds.moveTo(144,55); folds.cubicTo(128,48,117,62,128,74); folds.cubicTo(135,82,143,79,147,73);
            folds.moveTo(119,55); folds.cubicTo(104,57,98,70,108,81); folds.cubicTo(119,91,134,85,131,101);
            folds.moveTo(118,119); folds.cubicTo(117,104,105,110,99,99); folds.cubicTo(93,88,100,81,106,80);
            shuffleChips();
        }
        private void shuffleChips() {
            List<IdePracticeHistory.Problem> flashing = new ArrayList<>(pool); Collections.shuffle(flashing);
            for (int i=0;i<chips.length;i++) {
                IdePracticeHistory.Problem item=flashing.get(i%flashing.size());
                String title=item.title.codePointCount(0,item.title.length())>8
                    ?item.title.substring(0,item.title.offsetByCodePoints(0,8))+"…":item.title;
                chips[i]="#"+item.id+"  "+title;
            }
        }
        void start(Runnable chosen) {
            stop(); shuffleChips(); phase=0;
            animator=ValueAnimator.ofFloat(0,1); animator.setDuration(2800); animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(frame->{phase=(float)frame.getAnimatedValue();invalidate();});
            animator.addListener(new AnimatorListenerAdapter(){@Override public void onAnimationEnd(Animator animation){animator=null;chosen.run();}});
            if (ValueAnimator.areAnimatorsEnabled()) animator.start();
            else { phase=1; animator=null; invalidate(); chosen.run(); }
        }
        void stop(){if(animator!=null){animator.removeAllListeners();animator.cancel();animator=null;}}
        @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float density=getResources().getDisplayMetrics().density;
            canvas.save();canvas.scale(density,density);
            float w=getWidth()/density,h=getHeight()/density,x=w/2,y=h*.6f;
            float time=phase*2800, energy=phase<.78f?1:Math.max(0,(1-phase)/.22f);
            float pulse=1+.045f*(float)Math.sin(phase*85)*energy;
            // Bare problem titles fan outward, without cards, borders or shadows.
            for(int i=0;i<chips.length;i++) {
                float age=(time-i*55)/(780f+(i%3)*100);
                if(age<=0||age>=1)continue;
                float angle=(float)Math.toRadians(-163+(i*47%147));
                float distance=35+115*(1-(1-age)*(1-age));
                float cx=x+(float)Math.cos(angle)*distance,cy=y-24+(float)Math.sin(angle)*distance;
                float alpha=Math.min(1,age*7)*Math.min(1,(1-age)*5)*energy;
                chip(canvas,chips[i],cx,cy,w,alpha,(i%5-2)*3.5f,(float)Math.min(1,.55+age*3));
            }
            // Nervous sparks and small, moving neuron connections frame the main silhouette.
            paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(1.5f);paint.setStyle(Paint.Style.STROKE);
            for(int i=0;i<7;i++) {
                float angle=(float)(i*Math.PI*2/7),radius=76+(float)Math.sin(phase*32+i)*5;
                paint.setColor(ColorUtils.setAlphaComponent(ink,(int)(120*energy)));
                float sx=x+(float)Math.cos(angle)*radius,sy=y+(float)Math.sin(angle)*radius*.7f;
                canvas.drawLine(sx,sy,sx+(float)Math.cos(angle)*8,sy+(float)Math.sin(angle)*8,paint);
            }
            canvas.save();canvas.translate(x,y);canvas.rotate((float)Math.sin(phase*62)*3.5f*energy);canvas.scale(pulse*.88f,pulse*.88f);canvas.translate(-80,-74);
            // Pen-style outline and folds only; the brain has no fill or glow.
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.1f);paint.setColor(ink);canvas.drawPath(outline,paint);
            paint.setStrokeWidth(1.8f);paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(ColorUtils.setAlphaComponent(ink,210));canvas.drawPath(folds,paint);
            paint.setStrokeWidth(1.2f);
            float[][] nodes={{45,56},{61,97},{105,48},{126,73},{81,65}};
            for(int i=0;i<nodes.length;i++){
                paint.setColor(ColorUtils.setAlphaComponent(ink,140+(int)(90*(.5+.5*Math.sin(phase*38+i)))));
                canvas.drawCircle(nodes[i][0],nodes[i][1],1.8f,paint);
            }
            canvas.restore();canvas.restore();
        }
        private void chip(Canvas canvas,String title,float x,float y,float width,float alpha,float tilt,float scale) {
            paint.setStyle(Paint.Style.FILL);
            paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));paint.setTextSize(10.5f);
            float size=Math.min(width-20,paint.measureText(title)+8);
            x=Math.max(size/2+5,Math.min(width-size/2-5,x));y=Math.max(15,y);
            canvas.save();canvas.translate(x,y);canvas.rotate(tilt);canvas.scale(scale,scale);
            paint.setColor(ColorUtils.setAlphaComponent(ink,(int)(alpha*255)));paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(title,0,-(paint.ascent()+paint.descent())/2,paint);canvas.restore();
        }
    }
}
