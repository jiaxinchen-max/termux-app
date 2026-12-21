package com.termux.ui.files.network;

import android.content.Context;
import android.os.Build;
import android.util.AtomicFile;

import java.io.*;
import java.security.KeyStore;
import java.util.*;

import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** No plaintext fallback, including on API21/22. Never accepts arbitrary paths as secret IDs. */
public final class SecretStore {
    private static final String ALIAS = "termux.network.browser.credentials.v1";
    private static final Map<String, Secrets> LIVE = new HashMap<>();
    private final File directory;

    public SecretStore(Context context) {
        directory = new File(context.getNoBackupFilesDir(), "network-secrets");
    }

    private File path(String id) throws IOException {
        try {
            UUID.fromString(id);
        } catch (RuntimeException e) {
            throw new IOException("invalid_id");
        }
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IOException("secret_store_unavailable");
        return new File(directory, id + ".enc");
    }

    public boolean canPersist() {
        return Build.VERSION.SDK_INT >= 23;
    }

    public synchronized void save(String id, Secrets secret, boolean remember) throws IOException {
        File target = path(id);
        if (!remember) new AtomicFile(target).delete();
        if (remember) {
            if (!canPersist()) throw new IOException("secure_storage_unavailable");
            byte[] clear = null;
            FileOutputStream out = null;
            AtomicFile atomic = new AtomicFile(target);
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream data = new DataOutputStream(bytes);
                data.writeUTF(new String(secret.password));
                data.writeUTF(new String(secret.passphrase));
                data.writeInt(secret.key.length);
                data.write(secret.key);
                data.flush();
                clear = bytes.toByteArray();
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, Api23.key());
                byte[] encrypted = cipher.doFinal(clear), iv = cipher.getIV();
                out = atomic.startWrite();
                out.write(iv.length);
                out.write(iv);
                out.write(encrypted);
                atomic.finishWrite(out);
            } catch (Exception e) {
                if (out != null) atomic.failWrite(out);
                throw new IOException("secure_storage_unavailable", e);
            } finally {
                if (clear != null) Arrays.fill(clear, (byte) 0);
            }
        }
        synchronized (LIVE) {
            Secrets old = LIVE.put(id, secret.copy());
            if (old != null) old.close();
        }
    }

    public Secrets load(String id) throws IOException {
        synchronized (LIVE) {
            Secrets found = LIVE.get(id);
            if (found != null) return found.copy();
        }
        File p = path(id);
        if ((!p.exists() && !new File(p.getPath() + ".bak").exists()) || !canPersist()) return null;
        byte[] clear = null;
        try {
            byte[] bytes = new AtomicFile(p).readFully();
            int size = bytes[0] & 255;
            if (size != 12 || bytes.length < size + 17) throw new IOException("invalid_secret");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    Api23.key(),
                    new GCMParameterSpec(128, Arrays.copyOfRange(bytes, 1, 1 + size)));
            clear = cipher.doFinal(bytes, 1 + size, bytes.length - 1 - size);
            DataInputStream data = new DataInputStream(new ByteArrayInputStream(clear));
            char[] password = data.readUTF().toCharArray(), phrase = data.readUTF().toCharArray();
            int length = data.readInt();
            if (length < 0 || length > 1024 * 1024) throw new IOException("invalid_secret");
            byte[] key = new byte[length];
            data.readFully(key);
            Secrets result = new Secrets(password, key, phrase);
            Arrays.fill(password, '\0');
            Arrays.fill(phrase, '\0');
            Arrays.fill(key, (byte) 0);
            return result;
        } catch (Exception e) {
            throw new IOException("saved_credentials_unavailable", e);
        } finally {
            if (clear != null) Arrays.fill(clear, (byte) 0);
        }
    }

    public void forgetSession(String id) {
        synchronized (LIVE) {
            Secrets old = LIVE.remove(id);
            if (old != null) old.close();
        }
    }

    public void delete(String id) throws IOException {
        forgetSession(id);
        new AtomicFile(path(id)).delete();
    }

    @android.annotation.TargetApi(23)
    private static final class Api23 {
        static synchronized javax.crypto.SecretKey key() throws Exception {
            KeyStore store = KeyStore.getInstance("AndroidKeyStore");
            store.load(null);
            if (!store.containsAlias(ALIAS)) {
                KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
                generator.init(
                        new android.security.keystore.KeyGenParameterSpec.Builder(
                                        ALIAS,
                                        android.security.keystore.KeyProperties.PURPOSE_ENCRYPT
                                                | android.security.keystore.KeyProperties
                                                        .PURPOSE_DECRYPT)
                                .setBlockModes("GCM")
                                .setEncryptionPaddings("NoPadding")
                                .build());
                generator.generateKey();
            }
            return (javax.crypto.SecretKey) store.getKey(ALIAS, null);
        }
    }
}
