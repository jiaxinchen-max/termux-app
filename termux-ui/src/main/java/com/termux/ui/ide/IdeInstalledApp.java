package com.termux.ui.ide;

import android.content.*;
import android.os.Build;
import java.io.IOException;

/** Mirrors AndroidIDE's API33 IntentSender / older launcher-intent platform split. */
public final class IdeInstalledApp {
    private IdeInstalledApp() { }
    public static void launch(Context context, IdeLaunchTargets.Target target) throws UnavailableException {
        if (!IdeLaunchTargets.validApplicationId(target.applicationId)) throw new UnavailableException();
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                context.getPackageManager().getLaunchIntentSenderForPackage(target.applicationId)
                    .sendIntent(context, 0, null, null, null);
            } else {
                Intent intent = context.getPackageManager().getLaunchIntentForPackage(target.applicationId);
                if (intent == null || intent.getComponent() == null
                        || !target.applicationId.equals(intent.getComponent().getPackageName())) throw new UnavailableException();
                context.startActivity(intent);
            }
        } catch (UnavailableException error) { throw error; }
        catch (Exception error) { throw new UnavailableException(); }
    }
    public static final class UnavailableException extends IOException { }
}
