package com.termux.ui.activity;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.*;
import android.widget.*;

import androidx.core.content.ContextCompat;

import com.termux.ui.R;

/** Shared presentation for local and protocol entries; never decides what opening a file means. */
public final class BrowserEntryViews {
    private BrowserEntryViews() {}

    private static int icon(String title, boolean folder) {
        if (folder) return R.drawable.local_games_ic_folder;
        String n = title.toLowerCase(java.util.Locale.ROOT);
        if (n.matches(".*\\.(png|jpe?g|gif|webp|bmp|svg)$")) return R.drawable.network_ic_image;
        if (n.matches(".*\\.(zip|7z|rar|tar|gz|xz|bz2|archive)$"))
            return R.drawable.network_ic_archive;
        if (n.matches(".*\\.(exe|msi|bat|com)$")) return R.drawable.network_ic_program;
        if (n.matches(".*\\.(mp3|ogg|wav|flac|mp4|mkv|webm)$")) return R.drawable.network_ic_media;
        return R.drawable.local_games_ic_file;
    }

    private static int dp(Context c, int n) {
        return Math.round(n * c.getResources().getDisplayMetrics().density);
    }

    public static LinearLayout row(
            Context context,
            String title,
            String subtitle,
            boolean folder,
            View.OnClickListener open,
            View.OnClickListener menu) {
        LinearLayout row =
                new LinearLayout(context) {
                    final Paint line = new Paint();

                    {
                        setWillNotDraw(false);
                        line.setColor(
                                ContextCompat.getColor(
                                        context, R.color.local_games_on_surface_secondary));
                        line.setAlpha(32);
                    }

                    @Override
                    protected void onDraw(Canvas canvas) {
                        super.onDraw(canvas);
                        canvas.drawLine(
                                dp(context, 50),
                                getHeight() - 1,
                                getWidth(),
                                getHeight() - 1,
                                line);
                    }
                };
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(context, 60));
        row.setPadding(dp(context, 8), dp(context, 4), 0, dp(context, 4));
        row.setBackgroundResource(R.drawable.local_games_bg_file_tile);
        row.setOnClickListener(open);
        if (menu != null)
            row.setOnLongClickListener(
                    v -> {
                        menu.onClick(v);
                        return true;
                    });
        ImageView icon = new ImageView(context);
        icon.setImageResource(icon(title, folder));
        icon.setContentDescription(null);
        row.addView(icon, new LinearLayout.LayoutParams(dp(context, 30), dp(context, 30)));
        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1);
        textParams.setMarginStart(dp(context, 12));
        row.addView(texts, textParams);
        TextView name = new TextView(context);
        name.setText(title);
        name.setTextSize(14);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        name.setTextColor(ContextCompat.getColor(context, R.color.local_games_on_surface));
        texts.addView(name);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView secondary = new TextView(context);
            secondary.setText(subtitle);
            secondary.setTextSize(11);
            secondary.setSingleLine(true);
            secondary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            secondary.setTextColor(
                    ContextCompat.getColor(context, R.color.local_games_on_surface_secondary));
            texts.addView(secondary);
        }
        if (folder || menu != null) {
            ImageView end = new ImageView(context);
            end.setImageResource(
                    folder
                            ? R.drawable.local_games_ic_chevron_right
                            : R.drawable.local_games_ic_more_actions);
            end.setColorFilter(
                    ContextCompat.getColor(context, R.color.local_games_on_surface_secondary));
            end.setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14));
            if (!folder) {
                end.setContentDescription(context.getString(R.string.network_entry_actions, title));
                end.setOnClickListener(menu);
            } else end.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(end, new LinearLayout.LayoutParams(dp(context, 48), dp(context, 48)));
        }
        return row;
    }

    public static FrameLayout tile(
            Context context,
            String title,
            boolean folder,
            View.OnClickListener open,
            View.OnClickListener menu) {
        FrameLayout tile = new FrameLayout(context);
        tile.setBackgroundResource(R.drawable.local_games_bg_file_tile);
        tile.setOnClickListener(open);
        if (menu != null)
            tile.setOnLongClickListener(
                    v -> {
                        menu.onClick(v);
                        return true;
                    });
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(context, 4), dp(context, 6), dp(context, 4), dp(context, 2));
        tile.addView(box, new FrameLayout.LayoutParams(-1, -1));
        ImageView icon = new ImageView(context);
        icon.setImageResource(icon(title, folder));
        box.addView(icon, new LinearLayout.LayoutParams(dp(context, 36), dp(context, 36)));
        TextView label = new TextView(context);
        label.setText(title);
        label.setTextSize(10);
        label.setTextColor(ContextCompat.getColor(context, R.color.local_games_on_surface));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(2);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(context, 28));
        params.topMargin = dp(context, 2);
        box.addView(label, params);
        return tile;
    }
}
