package com.termux.ui.activity;

import android.app.Activity;
import android.content.*;
import android.content.res.Configuration;
import android.os.*;
import android.text.InputType;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;

import com.termux.ui.R;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.databinding.ActivityLocalGameFileManagerBinding;
import com.termux.ui.files.network.*;
import com.termux.ui.service.NetworkTransferService;

import java.io.*;
import java.text.DateFormat;
import java.util.*;

/** Native protocol browser. File payloads enter the existing local browser only after download. */
public final class NetworkFileBrowserActivity extends AppUiActivity {
    private ActivityLocalGameFileManagerBinding binding;
    private CollectionToolbar collection;
    private UiNavigation navigation;
    private NetworkBrowserModel model;
    private ConnectionStore connections;
    private SecretStore secrets;
    private TransferStore tasks;
    private String page = "connections", path;
    private RemoteConnection current, draft;
    private List<RemoteEntry> entries = Collections.emptyList();
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    private boolean selecting, hidden, reverse, testingForm, busy;
    private String sort = "name", browseError;
    private File localDirectory;
    private final LinkedHashSet<String> localSelected = new LinkedHashSet<>();
    private List<String> downloadSources;
    private AlertDialog challengeDialog;
    private NetworkBrowserModel.HostChallenge shownChallenge;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll =
            () -> {
                if (page.equals("tasks")) showTasks();
            };
    private byte[] privateKey = new byte[0];
    private EditText host, port, user, password, root, share, domain, label, charset, passphrase;
    private CheckBox remember, anonymous, keyAuth;
    private TextView keyPicker;
    private static final int KEY_REQUEST = 7201;
    private static final int ADD = 8001,
            TASKS = 8002,
            EDIT = 8003,
            DISCONNECT = 8004,
            UPLOAD = 8005,
            DOWNLOAD = 8006,
            RENAME = 8007,
            DETAILS = 8008,
            SORT = 8009,
            DATE = 8010,
            SIZE = 8011,
            REVERSE = 8012,
            CHOOSE = 8013,
            CANCEL_IO = 8014,
            TEST = 8015,
            SAVE = 8016;

    @Override
    protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        binding = ActivityLocalGameFileManagerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        connections = new ConnectionStore(this);
        secrets = new SecretStore(this);
        tasks = new TransferStore(this);
        model =
                new ViewModelProvider(this, new NetworkBrowserModel.Factory(getApplication()))
                        .get(NetworkBrowserModel.class);
        hidden =
                getSharedPreferences("local_games_settings", MODE_PRIVATE)
                        .getBoolean("file_manager_show_hidden", false);
        collection =
                new CollectionToolbar(
                        this,
                        binding.localGameFileManagerToolbar,
                        "file_manager",
                        R.string.network_title,
                        R.string.local_game_file_manager_help,
                        this::refresh,
                        () -> {
                            if (page.equals("remote")) renderRemote();
                            else if (page.startsWith("local")) renderLocal();
                        });
        binding.localGameFileManagerToolbar.setNavigationIcon(R.drawable.local_games_ic_back);
        binding.localGameFileManagerToolbar.setNavigationOnClickListener(v -> back());
        navigation = UiNavigation.install(this, R.id.local_games_navigation_file_manager, null);
        model.state.observe(this, this::renderState);
        try {
            NetworkTransferService.recover(this);
        } catch (IOException e) {
            error(e);
        }
        NetworkBrowserModel.State retained = model.state.getValue();
        if (getIntent().getBooleanExtra("tasks", false)) showTasks();
        else if (retained != null && retained.connection != null) {
            current = retained.connection;
            path = retained.path;
            page = "remote";
            renderState(retained);
        } else if (state != null && state.getString("connection") != null) {
            try {
                current = connections.get(state.getString("connection"));
                path = RemotePath.scoped(current.root, state.getString("path", current.root));
                page = "remote";
                model.browse(current, path, false);
            } catch (IOException e) {
                showConnections();
                error(e);
            }
        } else showConnections();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getBooleanExtra("tasks", false)) showTasks();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (current != null) {
            out.putString("connection", current.id);
            out.putString("path", path);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        navigation.updateConfiguration();
        if (page.equals("remote")) renderRemote();
        else if (page.startsWith("local")) renderLocal();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (page.equals("tasks")) showTasks();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(poll);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(poll);
        if (challengeDialog != null) challengeDialog.dismiss();
        Arrays.fill(privateKey, (byte) 0);
        if (page.equals("form")) clearUnsavedCredentials();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        back();
    }

    private void back() {
        if (page.startsWith("local")) {
            if (localDirectory == null) {
                page = "remote";
                renderRemote();
                return;
            }
            File parent = localDirectory.getParentFile();
            if (parent == null || isLocalRoot(localDirectory)) localDirectory = null;
            else localDirectory = parent;
            localSelected.clear();
            renderLocal();
        } else if (page.equals("form")) {
            model.cancel();
            testingForm = false;
            page = "connections";
            clearKey();
            clearUnsavedCredentials();
            showConnections();
        } else if (page.equals("remote")) {
            if (selecting) {
                selecting = false;
                selected.clear();
                renderRemote();
            } else if (busy) {
                model.cancel();
                showConnections();
            } else if (path != null && !path.equals(current.root)) {
                try {
                    browse(RemotePath.parent(path));
                } catch (IOException e) {
                    error(e);
                }
            } else {
                model.cancel();
                current = null;
                showConnections();
            }
        } else if (page.equals("connections")) finish();
        else if (page.equals("tasks") && current != null && path != null) browse(path);
        else showConnections();
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private void reset(String title, String location) {
        handler.removeCallbacks(poll);
        binding.localGameFileManagerToolbar.setTitle(title);
        binding.localGameFileManagerLocation.setText(location);
        binding.localGameFileManagerItems.removeAllViews();
        binding.localGameFileManagerItems.setColumnCount(columns());
        binding.localGameFileManagerProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        menu();
    }

    private int columns() {
        int width = getResources().getConfiguration().screenWidthDp - 32;
        boolean land =
                getResources().getConfiguration().orientation
                        == Configuration.ORIENTATION_LANDSCAPE;
        if (!page.equals("remote") && !page.startsWith("local")) return 1;
        return collection.isList()
                ? FileManagerGridColumns.listColumnsFor(width, land)
                : FileManagerGridColumns.columnsFor(width, land);
    }

    private void add(View view, boolean full, boolean tile) {
        GridLayout.LayoutParams p = new GridLayout.LayoutParams();
        int cols = columns();
        p.width =
                full
                        ? ViewGroup.LayoutParams.MATCH_PARENT
                        : Math.max(
                                1,
                                (Math.round(
                                                                getResources()
                                                                                .getConfiguration()
                                                                                .screenWidthDp
                                                                        * getResources()
                                                                                .getDisplayMetrics()
                                                                                .density)
                                                        - dp(32))
                                                / cols
                                        - dp(2));
        p.height = tile ? dp(80) : ViewGroup.LayoutParams.WRAP_CONTENT;
        p.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, full ? cols : 1);
        p.setMargins(dp(1), dp(1), dp(1), dp(1));
        binding.localGameFileManagerItems.addView(view, p);
    }

    private TextView text(String value) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(13);
        t.setTextColor(ContextCompat.getColor(this, R.color.local_games_on_surface_secondary));
        t.setPadding(dp(8), dp(12), dp(8), dp(12));
        return t;
    }

    private void message(String value) {
        add(text(value), true, false);
    }

    private void row(
            String name,
            String sub,
            boolean folder,
            View.OnClickListener open,
            View.OnClickListener actions) {
        add(BrowserEntryViews.row(this, name, sub, folder, open, actions), true, false);
    }

    private void showConnections() {
        page = "connections";
        busy = false;
        selected.clear();
        selecting = false;
        reset(getString(R.string.network_title), getString(R.string.network_protocols));
        try {
            List<RemoteConnection> list = connections.list();
            if (list.isEmpty()) message(getString(R.string.network_empty_connections));
            for (RemoteConnection c : list)
                row(
                        c.protocol.title,
                        c.address() + (c.label.isEmpty() ? "" : " · " + c.label),
                        false,
                        v -> connect(c),
                        v -> connectionMenu(v, c));
        } catch (IOException e) {
            message(errorText(NetworkErrors.code(e)));
        }
    }

    private void connectionMenu(View anchor, RemoteConnection c) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(0, EDIT, 0, R.string.network_edit);
        popup.getMenu().add(0, TEST, 1, R.string.network_test);
        popup.getMenu().add(0, R.id.browser_delete_selection, 2, R.string.browser_delete);
        popup.setOnMenuItemClickListener(
                item -> {
                    try {
                        if (item.getItemId() == TEST) {
                            current = c;
                            path = c.root;
                            page = "remote";
                            if (needCredentials(c)) return true;
                            model.browse(c, path, true);
                        } else if (!guardActive(c.id)) return true;
                        else if (item.getItemId() == EDIT) edit(c);
                        else
                            confirm(
                                    getString(R.string.browser_delete),
                                    getString(R.string.network_delete_connection),
                                    () -> {
                                        try {
                                            connections.delete(c.id);
                                            secrets.delete(c.id);
                                            showConnections();
                                        } catch (IOException e) {
                                            error(e);
                                        }
                                    });
                    } catch (IOException e) {
                        error(e);
                    }
                    return true;
                });
        popup.show();
    }

    private boolean guardActive(String id) throws IOException {
        if (tasks.active(id)) {
            messageDialog(getString(R.string.network_busy_connection));
            return false;
        }
        return true;
    }

    private boolean needCredentials(RemoteConnection c) throws IOException {
        Secrets stored = secrets.load(c.id);
        if (stored != null) {
            stored.close();
            return false;
        }
        edit(c);
        toast(R.string.network_error_credentials_required);
        return true;
    }

    private void connect(RemoteConnection c) {
        try {
            if (needCredentials(c)) return;
            current = c;
            path = c.root;
            page = "remote";
            selected.clear();
            selecting = false;
            model.browse(c, path, false);
        } catch (IOException e) {
            edit(c);
            error(e);
        }
    }

    private void browse(String location) {
        selected.clear();
        selecting = false;
        path = location;
        page = "remote";
        model.browse(current, path, false);
    }

    private void renderState(NetworkBrowserModel.State state) {
        if (state == null || state.connection == null) return;
        if (page.equals("form") && !testingForm) return;
        if (!page.equals("remote") && !testingForm) return;
        current = state.connection;
        path = state.path;
        busy = state.busy;
        if (testingForm) {
            binding.localGameFileManagerProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
            enableForm(!busy);
            menu();
            if (!busy) {
                testingForm = false;
                if (state.error != null) messageDialog(errorText(state.error));
                else if (state.tested) {
                    draft.hostKey = state.connection.hostKey;
                    toast(R.string.network_test_success);
                }
            }
        } else {
            entries = state.entries;
            browseError = state.error;
            renderRemote();
            if (state.tested) toast(R.string.network_test_success);
        }
        if (state.challenge != null && shownChallenge != state.challenge) {
            shownChallenge = state.challenge;
            NetworkBrowserModel.HostChallenge challenge = state.challenge;
            challengeDialog =
                    new FrostedDialogBuilder(this)
                            .setTitle(
                                    challenge.changed
                                            ? R.string.network_hostkey_changed
                                            : R.string.network_hostkey_new)
                            .setMessage(
                                    getString(
                                            R.string.network_hostkey_body,
                                            challenge.address,
                                            challenge.fingerprint))
                            .setPositiveButton(
                                    R.string.network_trust,
                                    (d, w) -> challenge.answer.complete(true))
                            .setNegativeButton(
                                    android.R.string.cancel,
                                    (d, w) -> challenge.answer.complete(false))
                            .create();
            challengeDialog.setOnCancelListener(d -> challenge.answer.complete(false));
            challengeDialog.show();
        }
    }

    private String subtitle(RemoteEntry e) {
        if (e.link) return getString(R.string.network_link);
        String date =
                e.modified < 0
                        ? getString(R.string.network_unknown)
                        : DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                .format(new Date(e.modified));
        return (e.directory
                        ? getString(R.string.network_folder)
                        : e.size < 0
                                ? getString(R.string.network_unknown)
                                : Formatter.formatShortFileSize(this, e.size))
                + " · "
                + date;
    }

    private void renderRemote() {
        if (current == null) return;
        if (!busy && browseError == null) {
            Set<String> visible = new HashSet<>();
            for (RemoteEntry entry : entries)
                if (hidden || !entry.name.startsWith(".")) visible.add(entry.path);
            selected.retainAll(visible);
        }
        page = "remote";
        reset(
                current.protocol.title,
                current.address()
                        + path
                        + "\n"
                        + getString(R.string.network_count, entries.size(), selected.size()));
        if (busy) {
            message(getString(R.string.network_working));
            return;
        }
        if (browseError != null) {
            message(errorText(browseError));
            row(getString(R.string.network_retry), null, false, v -> connect(current), null);
            return;
        }
        List<RemoteEntry> list = new ArrayList<>();
        for (RemoteEntry e : entries) if (hidden || !e.name.startsWith(".")) list.add(e);
        Comparator<RemoteEntry> comparator;
        if (sort.equals("date")) comparator = Comparator.comparingLong(e -> e.modified);
        else if (sort.equals("size")) comparator = Comparator.comparingLong(e -> e.size);
        else comparator = Comparator.comparing(e -> e.name, String.CASE_INSENSITIVE_ORDER);
        if (reverse) comparator = comparator.reversed();
        list.sort(Comparator.comparing((RemoteEntry e) -> !e.directory).thenComparing(comparator));
        if (list.isEmpty()) message(getString(R.string.network_empty));
        for (RemoteEntry e : list) {
            View.OnClickListener open =
                    v -> {
                        if (selecting) {
                            if (!selected.remove(e.path)) selected.add(e.path);
                            renderRemote();
                        } else if (e.link)
                            messageDialog(getString(R.string.network_error_link_not_followed));
                        else if (e.directory) browse(e.path);
                        else details(e);
                    };
            View.OnClickListener actions =
                    v -> {
                        if (selecting) open.onClick(v);
                        else entryMenu(v, e);
                    };
            View view =
                    collection.isList()
                            ? BrowserEntryViews.row(
                                    this, e.name, subtitle(e), e.directory, open, actions)
                            : BrowserEntryViews.tile(this, e.name, e.directory, open, actions);
            if (selecting) {
                CheckBox check = new CheckBox(this);
                check.setClickable(false);
                check.setFocusable(false);
                check.setChecked(selected.contains(e.path));
                if (view instanceof FrameLayout)
                    ((FrameLayout) view)
                            .addView(
                                    check,
                                    new FrameLayout.LayoutParams(
                                            dp(32), dp(32), Gravity.TOP | Gravity.END));
                else
                    ((LinearLayout) view)
                            .addView(check, 0, new LinearLayout.LayoutParams(dp(32), dp(32)));
            }
            view.setSelected(selected.contains(e.path));
            add(view, false, !collection.isList());
        }
    }

    private void entryMenu(View anchor, RemoteEntry e) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, DETAILS, 0, R.string.network_details);
        menu.getMenu().add(0, DOWNLOAD, 1, R.string.network_download);
        menu.getMenu().add(0, RENAME, 2, R.string.network_rename);
        menu.getMenu().add(0, R.id.browser_copy_selection, 3, R.string.browser_copy);
        menu.getMenu().add(0, R.id.browser_cut_selection, 4, R.string.browser_cut);
        menu.getMenu().add(0, R.id.browser_delete_selection, 5, R.string.browser_delete);
        menu.setOnMenuItemClickListener(
                item -> {
                    int id = item.getItemId();
                    if (id == DETAILS) details(e);
                    else if (id == DOWNLOAD) chooseDownload(Collections.singletonList(e.path));
                    else if (id == RENAME)
                        namePrompt(
                                getString(R.string.network_rename),
                                e.name,
                                name -> {
                                    try {
                                        submit(
                                                TransferJob.Action.RENAME,
                                                Collections.singletonList(e.path),
                                                RemotePath.child(RemotePath.parent(e.path), name));
                                    } catch (IOException err) {
                                        error(err);
                                    }
                                });
                    else if (id == R.id.browser_delete_selection)
                        delete(Collections.singletonList(e.path));
                    else
                        clipboard(
                                Collections.singletonList(e.path),
                                id == R.id.browser_cut_selection);
                    return true;
                });
        menu.show();
    }

    private void details(RemoteEntry e) {
        new FrostedDialogBuilder(this)
                .setTitle(e.name)
                .setMessage(subtitle(e) + "\n\n" + getString(R.string.network_download_first))
                .setPositiveButton(
                        R.string.network_download,
                        (d, w) -> chooseDownload(Collections.singletonList(e.path)))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void menu() {
        android.view.Menu menu = binding.localGameFileManagerToolbar.getMenu();
        menu.clear();
        if (page.equals("form")) {
            action(menu, SAVE, R.string.network_save, v -> saveForm(false))
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            action(menu, TEST, R.string.network_test, v -> saveForm(true));
            if (busy)
                action(
                        menu,
                        CANCEL_IO,
                        R.string.network_cancel_io,
                        v -> {
                            model.cancel();
                            testingForm = false;
                            busy = false;
                            enableForm(true);
                            menu();
                        });
            return;
        }
        if (page.equals("connections")) {
            action(menu, ADD, R.string.network_add, v -> edit(new RemoteConnection()))
                    .setIcon(R.drawable.local_games_ic_add)
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
            action(menu, TASKS, R.string.network_tasks, v -> showTasks());
            return;
        }
        if (page.equals("tasks")) {
            action(
                    menu,
                    android.R.id.button1,
                    R.string.local_games_collection_refresh,
                    v -> showTasks());
            return;
        }
        menu.add(
                        0,
                        R.id.local_games_action_refresh_directory,
                        0,
                        R.string.local_games_collection_refresh)
                .setIcon(R.drawable.local_games_ic_refresh)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(
                        0,
                        R.id.local_games_action_view_mode,
                        1,
                        collection.isList()
                                ? R.string.local_game_file_manager_view_grid
                                : R.string.local_game_file_manager_view_list)
                .setIcon(
                        collection.isList()
                                ? R.drawable.local_games_ic_view_grid
                                : R.drawable.local_games_ic_view_list)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        if (page.startsWith("local")) {
            if (page.equals("local-download"))
                action(menu, CHOOSE, R.string.network_choose_here, v -> downloadHere())
                        .setEnabled(localDirectory != null);
            else
                action(
                                menu,
                                CHOOSE,
                                R.string.network_upload_selected,
                                v -> {
                                    if (!localSelected.isEmpty()) {
                                        List<String> sources = new ArrayList<>(localSelected);
                                        page = "remote";
                                        renderRemote();
                                        submit(TransferJob.Action.UPLOAD, sources, path);
                                    }
                                })
                        .setEnabled(!localSelected.isEmpty());
            return;
        }
        android.view.SubMenu create = menu.addSubMenu(getString(R.string.browser_new));
        create.getItem()
                .setIcon(R.drawable.local_games_ic_add)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        action(create, R.id.browser_new_file, R.string.browser_new_file, v -> create(false));
        action(create, R.id.browser_new_folder, R.string.browser_new_folder, v -> create(true));
        action(menu, UPLOAD, R.string.network_upload, v -> chooseUpload());
        BrowserTransferClipboard clip = BrowserTransferClipboard.get();
        if (clip != null) action(menu, R.id.browser_paste, R.string.browser_paste, v -> paste());
        action(
                menu,
                R.id.browser_select,
                R.string.browser_select,
                v -> {
                    selecting = !selecting;
                    selected.clear();
                    renderRemote();
                });
        if (selecting) {
            action(
                    menu,
                    R.id.browser_select_all,
                    R.string.browser_select_all,
                    v -> {
                        for (RemoteEntry e : entries)
                            if (hidden || !e.name.startsWith(".")) selected.add(e.path);
                        renderRemote();
                    });
            action(
                            menu,
                            DOWNLOAD,
                            R.string.network_download,
                            v -> chooseDownload(new ArrayList<>(selected)))
                    .setEnabled(!selected.isEmpty());
            action(
                            menu,
                            R.id.browser_copy_selection,
                            R.string.browser_copy,
                            v -> clipboard(new ArrayList<>(selected), false))
                    .setEnabled(!selected.isEmpty());
            action(
                            menu,
                            R.id.browser_cut_selection,
                            R.string.browser_cut,
                            v -> clipboard(new ArrayList<>(selected), true))
                    .setEnabled(!selected.isEmpty());
            action(
                            menu,
                            R.id.browser_delete_selection,
                            R.string.browser_delete,
                            v -> delete(new ArrayList<>(selected)))
                    .setEnabled(!selected.isEmpty());
        }
        action(
                        menu,
                        R.id.browser_show_hidden,
                        R.string.browser_show_hidden,
                        v -> {
                            hidden = !hidden;
                            getSharedPreferences("local_games_settings", MODE_PRIVATE)
                                    .edit()
                                    .putBoolean("file_manager_show_hidden", hidden)
                                    .apply();
                            renderRemote();
                        })
                .setCheckable(true)
                .setChecked(hidden);
        android.view.SubMenu order = menu.addSubMenu(R.string.network_sort);
        action(
                order,
                SORT,
                R.string.network_sort_name,
                v -> {
                    sort = "name";
                    renderRemote();
                });
        action(
                order,
                DATE,
                R.string.network_sort_date,
                v -> {
                    sort = "date";
                    renderRemote();
                });
        action(
                order,
                SIZE,
                R.string.network_sort_size,
                v -> {
                    sort = "size";
                    renderRemote();
                });
        action(
                        order,
                        REVERSE,
                        R.string.network_sort_reverse,
                        v -> {
                            reverse = !reverse;
                            renderRemote();
                        })
                .setCheckable(true)
                .setChecked(reverse);
        action(menu, TASKS, R.string.network_tasks, v -> showTasks());
        action(
                menu,
                EDIT,
                R.string.network_edit,
                v -> {
                    try {
                        if (guardActive(current.id)) edit(current);
                    } catch (IOException e) {
                        error(e);
                    }
                });
        action(
                menu,
                DISCONNECT,
                R.string.network_disconnect,
                v -> {
                    try {
                        if (guardActive(current.id)) {
                            model.cancel();
                            secrets.forgetSession(current.id);
                            current = null;
                            showConnections();
                        }
                    } catch (IOException e) {
                        error(e);
                    }
                });
        if (busy) {
            for (int i = 0; i < menu.size(); i++) menu.getItem(i).setEnabled(false);
            action(
                    menu,
                    CANCEL_IO,
                    R.string.network_cancel_io,
                    v -> {
                        model.cancel();
                        showConnections();
                    });
        }
    }

    private MenuItem action(
            android.view.Menu m, int id, int title, java.util.function.Consumer<MenuItem> action) {
        return m.add(0, id, m.size(), title)
                .setOnMenuItemClickListener(
                        item -> {
                            action.accept(item);
                            return true;
                        });
    }

    private void refresh() {
        if (page.equals("remote") && current != null) model.browse(current, path, false);
        else if (page.equals("tasks")) showTasks();
        else if (page.startsWith("local")) renderLocal();
        else showConnections();
    }

    private void create(boolean folder) {
        namePrompt(
                getString(folder ? R.string.browser_new_folder : R.string.browser_new_file),
                "",
                name -> {
                    try {
                        submit(
                                folder ? TransferJob.Action.MKDIR : TransferJob.Action.CREATE,
                                Collections.emptyList(),
                                RemotePath.child(path, name));
                    } catch (IOException e) {
                        error(e);
                    }
                });
    }

    private void clipboard(List<String> paths, boolean cut) {
        BrowserTransferClipboard.set(current.id, paths, cut);
        selecting = false;
        selected.clear();
        renderRemote();
    }

    private void paste() {
        BrowserTransferClipboard clip = BrowserTransferClipboard.get();
        if (clip == null) return;
        if (clip.remote()) {
            if (!clip.connectionId.equals(current.id) || !clip.cut) {
                messageDialog(getString(R.string.network_remote_clipboard_help));
                return;
            }
            submit(TransferJob.Action.MOVE, clip.paths, path);
        } else if (clip.cut) messageDialog(getString(R.string.network_cross_move));
        else submit(TransferJob.Action.UPLOAD, clip.paths, path);
    }

    private void delete(List<String> sources) {
        if (sources.isEmpty()) return;
        confirm(
                getString(R.string.browser_delete),
                getString(R.string.network_delete_confirm, sources.size()),
                () -> submit(TransferJob.Action.DELETE, sources, ""));
    }

    private void submit(TransferJob.Action action, List<String> sources, String destination) {
        try {
            if (current == null || needCredentials(current)) return;
            TransferJob job =
                    new TransferJob(
                            current.copy(),
                            action,
                            sources,
                            destination,
                            current.protocol != RemoteConnection.Protocol.SMB);
            boolean writes =
                    action == TransferJob.Action.UPLOAD
                            || action == TransferJob.Action.CREATE
                            || action == TransferJob.Action.MOVE
                            || action == TransferJob.Action.RENAME;
            Runnable execute =
                    () -> {
                        try {
                            NetworkTransferService.submit(this, job);
                            BrowserTransferClipboard.clear();
                            selected.clear();
                            selecting = false;
                            toast(R.string.network_task_started);
                            showTasks();
                        } catch (IOException e) {
                            error(e);
                        }
                    };
            if (writes && current.protocol != RemoteConnection.Protocol.SMB)
                new FrostedDialogBuilder(this)
                        .setTitle(R.string.network_publish_title)
                        .setMessage(
                                getString(
                                        R.string.network_publish_body,
                                        current.protocol.title,
                                        current.address() + destination))
                        .setPositiveButton(R.string.network_publish_accept, (d, w) -> execute.run())
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            else execute.run();
        } catch (IOException e) {
            error(e);
        }
    }

    private void chooseDownload(List<String> sources) {
        if (sources.isEmpty()) return;
        downloadSources = new ArrayList<>(sources);
        localDirectory = null;
        localSelected.clear();
        page = "local-download";
        renderLocal();
    }

    private void chooseUpload() {
        localDirectory = null;
        localSelected.clear();
        page = "local-upload";
        renderLocal();
    }

    private boolean isLocalRoot(File file) {
        try {
            for (File root : localRoots())
                if (file.getCanonicalFile().equals(root.getCanonicalFile())) return true;
        } catch (IOException ignored) {
        }
        return false;
    }

    private File[] localRoots() {
        return new File[] {
            new GameStoragePaths(getFilesDir()).getImportedGamesDirectory(),
            getFilesDir(),
            Environment.getExternalStorageDirectory()
        };
    }

    private void openLocal(File directory) {
        File shared = Environment.getExternalStorageDirectory();
        if (directory.getAbsolutePath().startsWith(shared.getAbsolutePath()))
            com.termux.ui.platform.ExternalStorageAccess.ensure(
                    this,
                    () -> {
                        localDirectory = directory;
                        localSelected.clear();
                        renderLocal();
                    });
        else {
            localDirectory = directory;
            localSelected.clear();
            renderLocal();
        }
    }

    private void renderLocal() {
        reset(
                getString(
                        page.equals("local-upload")
                                ? R.string.network_choose_upload
                                : R.string.network_select_destination),
                localDirectory == null
                        ? getString(R.string.local_game_file_manager_internal_storage)
                        : localDirectory.getPath());
        if (localDirectory == null) {
            File[] roots = localRoots();
            int[] names = {
                R.string.local_game_file_manager_game_files,
                R.string.local_game_file_manager_private_files,
                R.string.local_game_file_manager_shared_storage
            };
            for (int i = 0; i < roots.length; i++) {
                File f = roots[i];
                row(getString(names[i]), f.getPath(), true, v -> openLocal(f), null);
            }
            return;
        }
        try {
            LocalTransferGuard guard = new LocalTransferGuard(localRoots());
            guard.check(localDirectory);
            File[] files = localDirectory.listFiles();
            if (files == null) throw new IOException("directory_unavailable");
            Arrays.sort(
                    files,
                    Comparator.comparing((File f) -> !f.isDirectory())
                            .thenComparing(File::getName, String.CASE_INSENSITIVE_ORDER));
            for (File f : files) {
                if (!hidden && f.getName().startsWith(".")) continue;
                if (guard.link(f)) continue;
                if (page.equals("local-download") && !f.isDirectory()) continue;
                View.OnClickListener toggle =
                        v -> {
                            if (!localSelected.remove(f.getPath())) localSelected.add(f.getPath());
                            renderLocal();
                        };
                View.OnClickListener open =
                        v -> {
                            if (f.isDirectory()) openLocal(f);
                            else toggle.onClick(v);
                        };
                View row =
                        collection.isList()
                                ? BrowserEntryViews.row(
                                        this,
                                        f.getName(),
                                        f.isDirectory()
                                                ? getString(R.string.network_folder)
                                                : Formatter.formatShortFileSize(this, f.length()),
                                        f.isDirectory(),
                                        open,
                                        toggle)
                                : BrowserEntryViews.tile(
                                        this, f.getName(), f.isDirectory(), open, toggle);
                row.setSelected(localSelected.contains(f.getPath()));
                if (page.equals("local-upload")) {
                    CheckBox check = new CheckBox(this);
                    check.setContentDescription(
                            getString(R.string.browser_select) + " " + f.getName());
                    check.setChecked(localSelected.contains(f.getPath()));
                    check.setOnClickListener(toggle);
                    if (row instanceof FrameLayout)
                        ((FrameLayout) row)
                                .addView(
                                        check,
                                        new FrameLayout.LayoutParams(
                                                dp(48), dp(48), Gravity.TOP | Gravity.END));
                    else
                        ((LinearLayout) row)
                                .addView(check, 0, new LinearLayout.LayoutParams(dp(48), dp(48)));
                }
                add(row, false, !collection.isList());
            }
        } catch (IOException e) {
            message(errorText(NetworkErrors.code(e)));
        }
    }

    private void downloadHere() {
        if (localDirectory == null || downloadSources == null) return;
        File target = localDirectory;
        try {
            new LocalTransferGuard(localRoots()).check(target);
            page = "remote";
            submit(TransferJob.Action.DOWNLOAD, downloadSources, target.getCanonicalPath());
        } catch (IOException e) {
            error(e);
        }
    }

    private void showTasks() {
        page = "tasks";
        busy = false;
        reset(getString(R.string.network_tasks), "");
        try {
            List<TransferRecord> records = tasks.list();
            if (records.isEmpty()) message(getString(R.string.network_no_tasks));
            for (TransferRecord r : records) {
                String state = resource("network_task_state_" + r.state, r.state),
                        action = resource("network_action_" + r.action, r.action);
                row(
                        action + " · " + state,
                        getString(
                                R.string.network_progress,
                                r.completed,
                                r.total,
                                Formatter.formatShortFileSize(this, r.bytes)),
                        false,
                        v -> {
                            String detail =
                                    state
                                            + "\n"
                                            + getString(
                                                    R.string.network_progress,
                                                    r.completed,
                                                    r.total,
                                                    Formatter.formatShortFileSize(this, r.bytes));
                            if (!r.message.isEmpty()) detail += "\n\n" + errorText(r.message);
                            if (!r.destination.isEmpty()) detail += "\n\n" + r.destination;
                            for (String source : r.sources) detail += "\n" + source;
                            if (!r.partialPath.isEmpty())
                                detail +=
                                        "\n\n"
                                                + getString(
                                                        R.string.network_partial_file,
                                                        r.partialPath);
                            com.google.android.material.dialog.MaterialAlertDialogBuilder dialog =
                                    new FrostedDialogBuilder(this)
                                            .setTitle(action)
                                            .setMessage(detail)
                                            .setPositiveButton(android.R.string.ok, null);
                            if (r.active())
                                dialog.setNegativeButton(
                                        R.string.network_cancel_task,
                                        (d, w) -> {
                                            NetworkTransferService.cancel(this, r.id);
                                            showTasks();
                                        });
                            if (!r.localDirectory.isEmpty())
                                dialog.setNeutralButton(
                                        R.string.network_open_local,
                                        (d, w) ->
                                                startActivity(
                                                        new Intent(
                                                                        this,
                                                                        GameFileManagerActivity
                                                                                .class)
                                                                .putExtra(
                                                                        GameFileManagerActivity
                                                                                .EXTRA_INITIAL_DIRECTORY,
                                                                        r.localDirectory)));
                            dialog.show();
                        },
                        null);
            }
        } catch (IOException e) {
            message(errorText(NetworkErrors.code(e)));
        }
        handler.postDelayed(poll, 1000);
    }

    private String resource(String name, String fallback) {
        int id = getResources().getIdentifier(name, "string", getPackageName());
        return id == 0 ? fallback : getString(id);
    }

    private void edit(RemoteConnection value) {
        model.cancel();
        busy = false;
        testingForm = false;
        page = "form";
        clearKey();
        try {
            draft = value.copy();
        } catch (IOException e) {
            draft = value;
        }
        Secrets stored = null;
        try {
            stored = secrets.load(draft.id);
        } catch (IOException e) {
            error(e);
        }
        reset(getString(R.string.network_edit), "");
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(8), 0, dp(8), dp(16));
        add(form, true, false);
        Spinner protocol = new Spinner(this);
        protocol.setAdapter(
                new ArrayAdapter<>(
                        this,
                        android.R.layout.simple_spinner_dropdown_item,
                        new String[] {"SFTP", getString(R.string.network_ftp_plain), "Samba"}));
        form.addView(protocol, new LinearLayout.LayoutParams(-1, dp(48)));
        protocol.setSelection(draft.protocol.ordinal());
        label = field(form, R.string.network_label, draft.label, false);
        host = field(form, R.string.network_host, draft.host, false);
        port = field(form, R.string.network_port, Integer.toString(draft.port), false);
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        user = field(form, R.string.network_user, draft.user, false);
        password =
                field(
                        form,
                        R.string.network_password,
                        stored == null ? "" : new String(stored.password),
                        true);
        anonymous = check(form, R.string.network_anonymous, draft.anonymous);
        share = field(form, R.string.network_share, draft.share, false);
        domain = field(form, R.string.network_domain, draft.domain, false);
        root = field(form, R.string.network_root, draft.root, false);
        charset = field(form, R.string.network_charset, draft.charset, false);
        keyAuth = check(form, R.string.network_auth_key, draft.privateKey);
        keyPicker = text(getString(R.string.network_key_select));
        keyPicker.setMinHeight(dp(48));
        keyPicker.setTextColor(ContextCompat.getColor(this, R.color.local_games_primary));
        form.addView(keyPicker);
        String savedPassphrase = stored == null ? "" : new String(stored.passphrase);
        if (stored != null) {
            privateKey = stored.key.clone();
            stored.close();
        }
        updateKeyLabel();
        keyPicker.setOnClickListener(
                v -> {
                    Intent i =
                            new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                    .setType("*/*")
                                    .addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(i, KEY_REQUEST);
                });
        passphrase = field(form, R.string.network_passphrase, savedPassphrase, true);
        remember = check(form, R.string.network_remember, draft.remember && secrets.canPersist());
        remember.setEnabled(secrets.canPersist());
        if (!secrets.canPersist())
            androidx.appcompat.widget.TooltipCompat.setTooltipText(
                    remember, getString(R.string.network_no_keystore));
        Runnable visibility =
                () -> {
                    RemoteConnection.Protocol p =
                            RemoteConnection.Protocol.values()[protocol.getSelectedItemPosition()];
                    anonymous.setVisibility(
                            p == RemoteConnection.Protocol.FTP ? View.VISIBLE : View.GONE);
                    share.setVisibility(
                            p == RemoteConnection.Protocol.SMB ? View.VISIBLE : View.GONE);
                    domain.setVisibility(share.getVisibility());
                    charset.setVisibility(
                            p == RemoteConnection.Protocol.FTP ? View.VISIBLE : View.GONE);
                    keyAuth.setVisibility(
                            p == RemoteConnection.Protocol.SFTP ? View.VISIBLE : View.GONE);
                    boolean key = p == RemoteConnection.Protocol.SFTP && keyAuth.isChecked();
                    keyPicker.setVisibility(key ? View.VISIBLE : View.GONE);
                    passphrase.setVisibility(key ? View.VISIBLE : View.GONE);
                    password.setVisibility(
                            key || p == RemoteConnection.Protocol.FTP && anonymous.isChecked()
                                    ? View.GONE
                                    : View.VISIBLE);
                };
        keyAuth.setOnCheckedChangeListener((button, checked) -> visibility.run());
        anonymous.setOnCheckedChangeListener((button, checked) -> visibility.run());
        protocol.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    public void onNothingSelected(AdapterView<?> p) {}

                    public void onItemSelected(AdapterView<?> p, View view, int pos, long id) {
                        RemoteConnection.Protocol selected =
                                RemoteConnection.Protocol.values()[pos];
                        if (draft.protocol != selected) {
                            draft.protocol = selected;
                            port.setText(Integer.toString(selected.port));
                            draft.hostKey = "";
                        }
                        visibility.run();
                    }
                });
        visibility.run();
        menu();
    }

    private void enableForm(boolean enabled) {
        if (binding.localGameFileManagerItems.getChildCount() > 0)
            enableTree(binding.localGameFileManagerItems.getChildAt(0), enabled);
        if (remember != null) remember.setEnabled(enabled && secrets.canPersist());
    }

    private void enableTree(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++)
                enableTree(group.getChildAt(i), enabled);
        }
    }

    private EditText field(LinearLayout form, int hint, String value, boolean secret) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setText(value);
        input.setTextSize(14);
        input.setSingleLine(true);
        input.setInputType(
                secret
                        ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                        : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinHeight(dp(52));
        input.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26)
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        form.addView(input, new LinearLayout.LayoutParams(-1, -2));
        return input;
    }

    private CheckBox check(LinearLayout form, int label, boolean checked) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setChecked(checked);
        c.setMinHeight(dp(48));
        form.addView(c);
        return c;
    }

    private String value(EditText input) {
        return input.getText().toString();
    }

    private void saveForm(boolean test) {
        if (busy) return;
        try {
            String newHost = value(host).trim();
            int newPort = Integer.parseInt(value(port));
            if (!draft.host.equals(newHost) || draft.port != newPort) draft.hostKey = "";
            draft.host = newHost;
            draft.port = newPort;
            draft.label = value(label).trim();
            draft.user = value(user);
            draft.root = value(root).trim();
            draft.share = value(share).trim();
            draft.domain = value(domain);
            draft.charset = value(charset).trim();
            draft.anonymous =
                    draft.protocol == RemoteConnection.Protocol.FTP && anonymous.isChecked();
            draft.privateKey =
                    draft.protocol == RemoteConnection.Protocol.SFTP && keyAuth.isChecked();
            draft.remember = remember.isChecked();
            draft.validate();
            if (draft.privateKey && privateKey.length == 0)
                throw new IOException("credentials_required");
            try (Secrets auth =
                    new Secrets(
                            value(password).toCharArray(),
                            privateKey,
                            value(passphrase).toCharArray())) {
                secrets.save(draft.id, auth, draft.remember);
            }
            if (test) {
                testingForm = true;
                busy = true;
                model.browse(draft, draft.root, true);
            } else {
                connections.save(draft);
                current = draft;
                clearKey();
                page = "connections";
                showConnections();
            }
        } catch (NumberFormatException e) {
            port.setError(getString(R.string.network_required));
        } catch (IOException e) {
            error(e);
        }
    }

    private void updateKeyLabel() {
        if (keyPicker != null)
            keyPicker.setText(
                    privateKey.length == 0
                            ? R.string.network_key_select
                            : R.string.network_key_ready);
    }

    private void clearUnsavedCredentials() {
        if (draft == null) return;
        try {
            for (RemoteConnection saved : connections.list()) if (saved.id.equals(draft.id)) return;
            secrets.delete(draft.id);
        } catch (IOException ignored) {
            /* Preserve an existing encrypted credential if metadata is temporarily unreadable. */
        }
    }

    private void clearKey() {
        Arrays.fill(privateKey, (byte) 0);
        privateKey = new byte[0];
    }

    @Override
    protected void onActivityResult(int request, int result, @Nullable Intent data) {
        super.onActivityResult(request, result, data);
        if (request == KEY_REQUEST
                && result == Activity.RESULT_OK
                && data != null
                && data.getData() != null) {
            try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                if (in == null) throw new IOException("credentials_required");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] block = new byte[8192];
                int n;
                while ((n = in.read(block)) != -1) {
                    if (out.size() + n > 1024 * 1024) throw new IOException("key_too_large");
                    out.write(block, 0, n);
                }
                clearKey();
                privateKey = out.toByteArray();
                updateKeyLabel();
            } catch (IOException e) {
                error(e);
            }
        }
    }

    private void namePrompt(
            String title, String original, java.util.function.Consumer<String> action) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(original);
        input.setSelectAllOnFocus(true);
        AlertDialog d =
                new FrostedDialogBuilder(this)
                        .setTitle(title)
                        .setView(input)
                        .setPositiveButton(android.R.string.ok, null)
                        .setNegativeButton(android.R.string.cancel, null)
                        .create();
        d.show();
        com.termux.floatingime.AppKeyboard.register(this, d.getWindow());
        d.getButton(-1)
                .setOnClickListener(
                        v -> {
                            try {
                                String name = RemotePath.name(input.getText().toString());
                                d.dismiss();
                                action.accept(name);
                            } catch (IOException e) {
                                input.setError(getString(R.string.network_error_invalid_name));
                            }
                        });
    }

    private void confirm(String title, String body, Runnable action) {
        new FrostedDialogBuilder(this)
                .setTitle(title)
                .setMessage(body)
                .setPositiveButton(android.R.string.ok, (d, w) -> action.run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private String errorText(String code) {
        return resource("network_error_" + code, getString(R.string.network_error));
    }

    private void error(Exception e) {
        messageDialog(errorText(NetworkErrors.code(e)));
    }

    private void messageDialog(String message) {
        new FrostedDialogBuilder(this)
                .setTitle(R.string.network_error_title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void toast(int resource) {
        Toast.makeText(this, resource, Toast.LENGTH_SHORT).show();
    }
}
