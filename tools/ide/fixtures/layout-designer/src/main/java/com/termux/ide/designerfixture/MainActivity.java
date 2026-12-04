package com.termux.ide.designerfixture;

import android.app.Activity;
import android.os.Bundle;

/** The resource input is the actual designer output, not a second handwritten layout. */
public final class MainActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.main);
    }
}
