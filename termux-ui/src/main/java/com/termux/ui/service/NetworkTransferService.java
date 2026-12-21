package com.termux.ui.service;

import android.app.*;
import android.content.*;
import android.os.*;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.termux.ui.R;
import com.termux.ui.activity.NetworkFileBrowserActivity;
import com.termux.ui.files.network.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Single serial foreground owner. Restart reports interruption and never replays a mutation. */
public final class NetworkTransferService extends Service {
    private static final String CHANNEL = "network_file_transfers";
    private static final int NOTIFICATION = 23731;
    private static final Map<String, TransferJob> PENDING = new ConcurrentHashMap<>();
    private static final Set<String> LIVE =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static volatile NetworkTransferService instance;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<String, Future<?>> futures = new ConcurrentHashMap<>();
    private final Set<String> cancelled =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private volatile RemoteFileClient activeClient;
    private volatile String activeId;
    private TransferStore store;

    public static void recover(Context context) throws IOException {
        new TransferStore(context).recover(new HashSet<>(LIVE));
    }

    public static void submit(Context context, TransferJob job) throws IOException {
        synchronized (PENDING) {
            for (TransferRecord record : new TransferStore(context).list())
                if (record.id.equals(job.id)) return;
            if (!LIVE.add(job.id)) return;
        }
        try {
            new TransferStore(context).save(new TransferRecord(job));
            PENDING.put(job.id, job);
            ContextCompat.startForegroundService(
                    context,
                    new Intent(context, NetworkTransferService.class).putExtra("task", job.id));
        } catch (Exception e) {
            PENDING.remove(job.id);
            LIVE.remove(job.id);
            TransferRecord r = new TransferRecord(job);
            r.state = "FAILED";
            r.message = "task_start_failed";
            new TransferStore(context).save(r);
            throw new IOException("task_start_failed", e);
        }
    }

    public static void cancel(Context context, String id) {
        NetworkTransferService service = instance;
        if (service != null) service.cancelTask(id);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        store = new TransferStore(this);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel =
                    new NotificationChannel(
                            CHANNEL,
                            getString(R.string.network_tasks),
                            NotificationManager.IMPORTANCE_LOW);
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                    .createNotificationChannel(channel);
        }
        startForeground(NOTIFICATION, notification(getString(R.string.network_working)));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "cancel".equals(intent.getAction())) {
            cancelTask(intent.getStringExtra("task"));
            return START_NOT_STICKY;
        }
        String id = intent == null ? null : intent.getStringExtra("task");
        TransferJob job = id == null ? null : PENDING.remove(id);
        if (job == null) {
            if (LIVE.isEmpty()) stopSelf(startId);
            return START_NOT_STICKY;
        }
        FutureTask<Void> future =
                new FutureTask<>(
                        () -> {
                            run(job);
                            return null;
                        });
        futures.put(id, future);
        worker.execute(future);
        return START_NOT_STICKY;
    }

    private void cancelTask(String id) {
        if (id == null) return;
        cancelled.add(id);
        RemoteFileClient client = activeClient;
        if (id.equals(activeId)) {
            // Disconnect off the UI/main thread; SMB close may wait for transport shutdown.
            if (client != null) new Thread(client::close, "NetworkCancel").start();
            Future<?> f = futures.get(id);
            if (f != null) f.cancel(true);
        }
    }

    private Notification notification(String text) {
        Intent open = new Intent(this, NetworkFileBrowserActivity.class).putExtra("tasks", true);
        PendingIntent target =
                PendingIntent.getActivity(
                        this,
                        0,
                        open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder =
                new NotificationCompat.Builder(this, CHANNEL)
                        .setSmallIcon(R.drawable.local_games_ic_folder)
                        .setContentTitle(getString(R.string.network_tasks))
                        .setContentText(text)
                        .setContentIntent(target)
                        .setOngoing(!LIVE.isEmpty())
                        .setOnlyAlertOnce(true);
        if (activeId != null) {
            Intent cancel =
                    new Intent(this, NetworkTransferService.class)
                            .setAction("cancel")
                            .putExtra("task", activeId);
            builder.addAction(
                    0,
                    getString(android.R.string.cancel),
                    PendingIntent.getService(
                            this,
                            activeId.hashCode(),
                            cancel,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        }
        return builder.build();
    }

    private void update(TransferRecord r) throws IOException {
        r.updated = System.currentTimeMillis();
        store.save(r);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE))
                .notify(
                        NOTIFICATION,
                        notification(
                                getString(
                                        R.string.network_progress,
                                        r.completed,
                                        r.total,
                                        android.text.format.Formatter.formatShortFileSize(
                                                this, r.bytes))));
    }

    private void run(TransferJob job) {
        TransferRecord record = new TransferRecord(job);
        activeId = job.id;
        RemoteFileClient client = RemoteClients.create(job.connection);
        activeClient = client;
        try {
            if (cancelled.contains(job.id)) throw new InterruptedIOException("cancelled");
            record.state = "CONNECTING";
            update(record);
            try (Secrets secrets = new SecretStore(this).load(job.connection.id)) {
                if (secrets == null) throw new IOException("credentials_required");
                client.connect(job.connection, secrets, RemoteClients.pinned(job.connection));
            }
            record.state = "RUNNING";
            update(record);
            LocalTransferGuard guard =
                    new LocalTransferGuard(
                            getFilesDir(), Environment.getExternalStorageDirectory());
            final long[] last = {0};
            RemoteFileClient.Progress progress =
                    count -> {
                        record.bytes += count;
                        if (Thread.currentThread().isInterrupted() || cancelled.contains(job.id))
                            throw new InterruptedIOException("cancelled");
                        long now = System.currentTimeMillis();
                        if (now - last[0] > 500) {
                            last[0] = now;
                            update(record);
                        }
                    };
            RemoteTransfers transfers =
                    new RemoteTransfers(client, guard, progress, job.publishConsent, job.id);
            if (job.action == TransferJob.Action.CREATE) {
                try (InputStream empty = new ByteArrayInputStream(new byte[0])) {
                    client.upload(job.destination, empty, job.publishConsent, progress);
                }
                record.completed = 1;
            } else if (job.action == TransferJob.Action.MKDIR) {
                client.mkdir(job.destination);
                record.completed = 1;
            } else
                for (String source : job.sources) {
                    if (cancelled.contains(job.id) || Thread.currentThread().isInterrupted())
                        throw new InterruptedIOException("cancelled");
                    switch (job.action) {
                        case UPLOAD:
                            transfers.upload(
                                    new File(source),
                                    RemotePath.child(job.destination, new File(source).getName()));
                            break;
                        case DOWNLOAD:
                            transfers.download(
                                    source, new File(job.destination, RemotePath.basename(source)));
                            break;
                        case DELETE:
                            if (source.equals(job.connection.root))
                                throw new IOException("protected_root");
                            transfers.delete(source);
                            break;
                        case MOVE:
                            String target =
                                    RemotePath.child(job.destination, RemotePath.basename(source));
                            if (RemotePath.within(source, target))
                                throw new IOException("destination_inside_source");
                            client.rename(source, target, job.publishConsent);
                            break;
                        case RENAME:
                            client.rename(source, job.destination, job.publishConsent);
                            break;
                        default:
                            throw new IOException("invalid_operation");
                    }
                    record.completed++;
                    update(record);
                }
            record.state = "COMPLETED";
        } catch (Exception e) {
            record.state =
                    cancelled.contains(job.id) || Thread.currentThread().isInterrupted()
                            ? "CANCELLED"
                            : "FAILED";
            record.message = NetworkErrors.code(e);
            if (e instanceof RemoteTransfers.PartialUpload)
                record.partialPath = ((RemoteTransfers.PartialUpload) e).path;
        } finally {
            Thread.interrupted();
            client.close();
            activeClient = null;
            activeId = null;
            LIVE.remove(job.id);
            cancelled.remove(job.id);
            futures.remove(job.id);
            try {
                update(record);
            } catch (IOException ignored) {
            } // Disk failure leaves the prior active journal as interrupted, never success.
            if (LIVE.isEmpty())
                new Handler(Looper.getMainLooper())
                        .post(
                                () -> {
                                    if (LIVE.isEmpty()) {
                                        stopForeground(false);
                                        stopSelf();
                                    }
                                });
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        instance = null;
        RemoteFileClient client = activeClient;
        if (client != null) new Thread(client::close).start();
        worker.shutdownNow();
        Set<String> abandoned = new HashSet<>(futures.keySet());
        LIVE.removeAll(abandoned);
        for (String id : abandoned) PENDING.remove(id);
        try {
            store.recover(new HashSet<>(LIVE));
        } catch (IOException ignored) {
        }
        super.onDestroy();
    }
}
