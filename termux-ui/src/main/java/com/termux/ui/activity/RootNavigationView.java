package com.termux.ui.activity;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MenuItem;
import androidx.appcompat.view.SupportMenuInflater;
import com.termux.ui.R;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import java.util.function.IntPredicate;

/** Root destinations for portrait navigation. */
public final class RootNavigationView extends BottomNavigationView {
    public RootNavigationView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    /** Inflate only when the portrait bar is needed, with one presenter update. */
    public void prepareMenu(IntPredicate isVisible, int selected) {
        boolean rebuild = getMenu().size() == 0;
        boolean selectionChanged = false;
        getPresenter().setUpdateSuspended(true);
        try {
            // Unlike inflateMenu(), this does not force an intermediate presenter rebuild.
            if (rebuild) new SupportMenuInflater(getContext()).inflate(
                R.menu.local_games_bottom_navigation, getMenu());
            for (int index = 0; index < getMenu().size(); index++) {
                MenuItem item = getMenu().getItem(index);
                boolean visible = isVisible.test(item.getItemId());
                if (item.isVisible() != visible) {
                    item.setVisible(visible);
                    rebuild = true;
                }
            }
            MenuItem destination = getMenu().findItem(selected);
            if (destination != null && !destination.isChecked()) {
                destination.setChecked(true);
                selectionChanged = true;
            }
        } finally {
            getPresenter().setUpdateSuspended(false);
        }
        if (rebuild || selectionChanged) getPresenter().updateMenuView(rebuild);
    }

    @Override
    public int getMaxItemCount() { return 6; }
}
