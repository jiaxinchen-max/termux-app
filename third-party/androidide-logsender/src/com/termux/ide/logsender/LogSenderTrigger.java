/* AndroidIDE LogSender adaptation; GPL-3.0-or-later. */
package com.termux.ide.logsender;
import android.content.*;
/** The manifest restricts this restart signal to the host's signature permission. */
public final class LogSenderTrigger extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){LogSenderInstaller.install(context);}
}
