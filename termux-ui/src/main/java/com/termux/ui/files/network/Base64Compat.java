package com.termux.ui.files.network;

/** Android has Base64 since API8; java.util.Base64 is not available on API21. */
final class Base64Compat {
    static String encode(byte[] bytes) {
        return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
    }
}
