package com.termux.ui.wine.artwork;

import android.graphics.Bitmap;
import android.content.Context;
import android.widget.ImageView;
import com.termux.ui.R;
import com.termux.ui.activity.LibraryGridColumns;

/** The saved crop is the complete image; presentation must never crop it a second time. */
public final class GameArtworkPresentation {
    private GameArtworkPresentation() {}

    public static void rememberCardAspect(Context context, int width, int height) {
        if (width < 1 || height < 1) return;
        float ratio = width / (float)height;
        android.content.SharedPreferences preferences = context.getSharedPreferences("game-artwork-ui", 0);
        if (preferences.getFloat("card-aspect", 0) != ratio)
            preferences.edit().putFloat("card-aspect", ratio).apply();
    }

    public static float cardAspect(Context context) {
        float saved = context.getSharedPreferences("game-artwork-ui", 0).getFloat("card-aspect", 0);
        if (Float.isFinite(saved) && saved > 0) return saved;
        android.content.res.Resources resources = context.getResources();
        float density = resources.getDisplayMetrics().density;
        int width = Math.max(1, resources.getDisplayMetrics().widthPixels - Math.round(32*density));
        boolean landscape = resources.getConfiguration().orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        return LibraryGridColumns.cardWidthPx(width,
            LibraryGridColumns.columnsFor(Math.round(width/density), landscape), Math.round(4*density), density)
            / (float)resources.getDimensionPixelSize(R.dimen.local_game_card_cover_height);
    }

    public static void show(ImageView view, Bitmap bitmap, boolean automaticIcon) {
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int padding = bitmap == null || automaticIcon
            ? Math.round(4 * view.getResources().getDisplayMetrics().density) : 0;
        view.setPadding(padding, padding, padding, padding);
        if (bitmap == null) view.setImageResource(R.drawable.local_games_cover_placeholder);
        else view.setImageBitmap(bitmap);
    }
}
