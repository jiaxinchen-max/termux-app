package com.termux.ui.ide;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedDialogBuilder;
import java.io.File;
import java.util.*;

/** Search the actual synchronized module inventory without pretending to resolve Java references. */
public final class IdeIndexPanel {
    public interface OpenSource { void open(File file); }
    public static View create(Context context, IdeProjectIndex index, OpenSource open) {
        LinearLayout layout = new LinearLayout(context); layout.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(16 * context.getResources().getDisplayMetrics().density);
        layout.setPadding(padding, 0, padding, 0);
        layout.setId(R.id.ide_index_panel);
        TextView summary = new TextView(context);
        summary.setText(context.getString(R.string.ide_index_summary, index.modules.size(), index.issues.size()));
        IdeHelp.label(summary, R.string.ide_index_help);
        layout.addView(summary);
        EditText query = new EditText(context); query.setSingleLine(); query.setHint(R.string.ide_index_query);
        layout.addView(query);
        ArrayList<Entry> entries = new ArrayList<>();
        for (IdeProjectIndex.Module module : index.modules) {
            Set<String> sourceTypes = new HashSet<>();
            for (IdeProjectIndex.Source source : module.sources) {
                entries.add(new Entry(source.qualifiedName, module.path, context.getString(R.string.ide_index_source), source.file));
                sourceTypes.add(source.qualifiedName);
            }
            for (String name : module.classpathTypes) if (!sourceTypes.contains(name))
                entries.add(new Entry(name, module.path, context.getString(R.string.ide_index_dependency), null));
            for (String name : module.platformTypes) if (!sourceTypes.contains(name) && !module.classpathTypes.contains(name))
                entries.add(new Entry(name, module.path, context.getString(R.string.ide_index_platform), null));
        }
        entries.sort(Comparator.comparing((Entry entry) -> entry.name).thenComparing(entry -> entry.module));
        ListView list = new ListView(context);
        Entries adapter = new Entries(context, entries); list.setAdapter(adapter);
        TextView empty = new TextView(context); empty.setText(R.string.ide_index_empty);
        layout.addView(empty); list.setEmptyView(empty);
        layout.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { adapter.getFilter().filter(s); }
            public void afterTextChanged(Editable value) { }
        });
        Button issues = new Button(context);
        issues.setText(R.string.ide_index_issues);
        issues.setOnClickListener(view -> new FrostedDialogBuilder(context, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_index_issues).setMessage(index.issues.isEmpty()
                ? context.getString(R.string.ide_index_no_issues) : android.text.TextUtils.join("\n", index.issues))
            .setPositiveButton(android.R.string.ok, null).show());
        layout.addView(issues, 2);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Entry entry = adapter.getItem(position);
            if (entry.file != null) open.open(entry.file);
            else Toast.makeText(context, R.string.ide_index_binary_only, Toast.LENGTH_LONG).show();
        });
        return layout;
    }
    private static final class Entry {
        final String name, module, label, search;
        final File file;
        Entry(String name, String module, String kind, File file) {
            this.name = name; this.module = module; this.file = file;
            label = name + "\n" + module + " · " + kind;
            search = name.toLowerCase(Locale.ROOT);
        }
    }
    private static final class Entries extends BaseAdapter implements Filterable {
        private final Context context;
        private final List<Entry> all;
        private List<Entry> visible;
        Entries(Context context, List<Entry> entries) {
            this.context = context; all = entries; visible = entries.subList(0, Math.min(200, entries.size()));
        }
        public int getCount() { return visible.size(); }
        public Entry getItem(int position) { return visible.get(position); }
        public long getItemId(int position) { return position; }
        public View getView(int position, View recycled, ViewGroup parent) {
            TextView view = recycled instanceof TextView ? (TextView) recycled
                : (TextView) LayoutInflater.from(context).inflate(android.R.layout.simple_list_item_1, parent, false);
            view.setText(getItem(position).label); return view;
        }
        private final Filter filter = new Filter() {
            protected FilterResults performFiltering(CharSequence input) {
                String query = input == null ? "" : input.toString().toLowerCase(Locale.ROOT).trim();
                ArrayList<Entry> matches = new ArrayList<>();
                for (Entry entry : all) if (entry.search.contains(query)) {
                    matches.add(entry); if (matches.size() == 200) break;
                }
                FilterResults result = new FilterResults(); result.values = matches; result.count = matches.size(); return result;
            }
            @SuppressWarnings("unchecked") protected void publishResults(CharSequence input, FilterResults results) {
                visible = (List<Entry>) results.values; notifyDataSetChanged();
            }
        };
        public Filter getFilter() { return filter; }
    }
    private IdeIndexPanel() { }
}
