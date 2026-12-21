package com.termux.ui.files.network;

import java.util.Arrays;

public final class Secrets implements AutoCloseable {
    public final char[] password, passphrase;
    public final byte[] key;

    public Secrets(char[] password, byte[] key, char[] passphrase) {
        this.password = password.clone();
        this.key = key.clone();
        this.passphrase = passphrase.clone();
    }

    public Secrets copy() {
        return new Secrets(password, key, passphrase);
    }

    @Override
    public void close() {
        Arrays.fill(password, '\0');
        Arrays.fill(passphrase, '\0');
        Arrays.fill(key, (byte) 0);
    }
}
