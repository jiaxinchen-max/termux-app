package com.termux.ui.activity;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.*;

import com.termux.ui.files.network.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Retains the browsing session across recreation; UI never owns transport sockets or passwords. */
public final class NetworkBrowserModel extends AndroidViewModel {
    public static final class HostChallenge {
        final String address, key, fingerprint;
        final boolean changed;
        final CompletableFuture<Boolean> answer = new CompletableFuture<>();

        HostChallenge(RemoteConnection c, String key, String fingerprint) {
            address = c.address();
            this.key = key;
            this.fingerprint = fingerprint;
            changed = !c.hostKey.isEmpty();
        }
    }

    public static final class State {
        RemoteConnection connection;
        String path, status, error;
        List<RemoteEntry> entries = Collections.emptyList();
        boolean busy, tested;
        HostChallenge challenge;
    }

    final MutableLiveData<State> state = new MutableLiveData<>(new State());
    final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile RemoteFileClient client;
    private volatile int generation;
    private RemoteConnection connected;
    private Future<?> request;
    private HostChallenge pending;

    NetworkBrowserModel(Application app) {
        super(app);
    }

    public NetworkBrowserModel(Application app, boolean unused) {
        this(app);
    }

    public static final class Factory implements ViewModelProvider.Factory {
        private final Application app;

        public Factory(Application app) {
            this.app = app;
        }

        @Override
        public <T extends ViewModel> T create(Class<T> type) {
            return type.cast(new NetworkBrowserModel(app));
        }
    }

    void browse(RemoteConnection config, String path, boolean test) {
        State previous = state.getValue();
        if (previous != null && previous.busy) cancel();
        int token = ++generation;
        State loading = new State();
        loading.connection = config;
        loading.path = path;
        loading.busy = true;
        state.setValue(loading);
        request =
                executor.submit(
                        () -> {
                            try {
                                if (client == null
                                        || connected == null
                                        || !connected.id.equals(config.id)) {
                                    closeClient();
                                    RemoteFileClient opened = RemoteClients.create(config);
                                    client = opened;
                                    try (Secrets secrets =
                                            new SecretStore(getApplication()).load(config.id)) {
                                        if (secrets == null)
                                            throw new IOException("credentials_required");
                                        opened.connect(
                                                config,
                                                secrets,
                                                (key, fingerprint) -> {
                                                    if (generation != token)
                                                        throw new InterruptedIOException(
                                                                "cancelled");
                                                    if (config.hostKey.equals(key)) return;
                                                    HostChallenge challenge =
                                                            new HostChallenge(
                                                                    config, key, fingerprint);
                                                    pending = challenge;
                                                    main.post(
                                                            () -> {
                                                                if (generation == token) {
                                                                    State waiting = new State();
                                                                    waiting.connection = config;
                                                                    waiting.path = path;
                                                                    waiting.busy = true;
                                                                    waiting.challenge = challenge;
                                                                    state.setValue(waiting);
                                                                }
                                                            });
                                                    try {
                                                        if (!challenge.answer.get(
                                                                        2, TimeUnit.MINUTES)
                                                                || generation != token)
                                                            throw new IOException(
                                                                    "host_key_confirmation_required");
                                                        config.hostKey = key;
                                                        ConnectionStore store =
                                                                new ConnectionStore(
                                                                        getApplication());
                                                        boolean saved = false;
                                                        for (RemoteConnection old : store.list())
                                                            if (old.id.equals(config.id))
                                                                saved = true;
                                                        if (saved) store.save(config);
                                                    } catch (InterruptedException e) {
                                                        Thread.currentThread().interrupt();
                                                        throw new InterruptedIOException(
                                                                "cancelled");
                                                    } catch (ExecutionException
                                                            | TimeoutException e) {
                                                        throw new IOException(
                                                                "host_key_confirmation_required",
                                                                e);
                                                    } finally {
                                                        pending = null;
                                                    }
                                                });
                                    }
                                    connected = config;
                                }
                                State result = new State();
                                result.connection = config;
                                result.path = RemotePath.scoped(config.root, path);
                                result.status = client.status();
                                result.entries = client.list(result.path);
                                result.tested = test;
                                if (test) closeClient();
                                main.post(
                                        () -> {
                                            if (generation == token) state.setValue(result);
                                        });
                            } catch (Exception e) {
                                closeClient();
                                State failure = new State();
                                failure.connection = config;
                                failure.path = path;
                                failure.error = NetworkErrors.code(e);
                                main.post(
                                        () -> {
                                            if (generation == token) state.setValue(failure);
                                        });
                            }
                        });
    }

    void cancel() {
        generation++;
        HostChallenge h = pending;
        if (h != null) h.answer.complete(false);
        if (request != null) request.cancel(true);
        RemoteFileClient c = client;
        if (c != null) new Thread(c::close, "BrowserDisconnect").start();
        executor.execute(this::closeClient);
        state.setValue(new State());
    }

    private void closeClient() {
        RemoteFileClient c = client;
        client = null;
        connected = null;
        if (c != null) c.close();
    }

    @Override
    protected void onCleared() {
        cancel();
        executor.shutdownNow();
        super.onCleared();
    }
}
