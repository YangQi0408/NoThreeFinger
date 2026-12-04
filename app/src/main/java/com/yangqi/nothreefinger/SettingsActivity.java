package com.yangqi.nothreefinger;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Material 3 settings. The gesture hook and its API 101 contract are unchanged. */
public final class SettingsActivity extends AppCompatActivity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private final List<AppEntry> apps = new ArrayList<>();
    private final List<View> overviewViews = new ArrayList<>();
    private final List<View> headerViews = new ArrayList<>();
    private final SettingsApplication.Observer observer = this::render;
    private SettingsApplication settings;
    private AppAdapter adapter;
    private EmptyAdapter emptyAdapter;
    private View root;
    private String query = "";
    private boolean selectedOnly;
    private boolean loading = true;
    private boolean waiting = true;
    private boolean binding;
    private boolean previouslyFailed;
    private int loadGeneration;
    private int visibleCount;
    private Set<String> knownSelection = new HashSet<>();

    private static final class AppEntry {
        final String pkg;
        final String label;
        final Drawable icon;
        final boolean installed;
        AppEntry(String pkg, String label, Drawable icon, boolean installed) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
            this.installed = installed;
        }
    }

    private static final class AppRow {
        final AppEntry app;
        final boolean selected;
        final boolean enabled;
        AppRow(AppEntry app, boolean selected, boolean enabled) {
            this.app = app;
            this.selected = selected;
            this.enabled = enabled;
        }
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = (SettingsApplication) getApplication();
        if (savedInstanceState != null) {
            query = savedInstanceState.getString("query", "");
            selectedOnly = savedInstanceState.getBoolean("selected_only");
        }
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_settings);
        root = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });
        int surface = MaterialColors.getColor(root, com.google.android.material.R.attr.colorSurface);
        boolean light = MaterialColors.isColorLight(surface);
        WindowCompat.getInsetsController(getWindow(), root).setAppearanceLightStatusBars(light);
        WindowCompat.getInsetsController(getWindow(), root).setAppearanceLightNavigationBars(light);

        RecyclerView list = findViewById(R.id.apps_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setItemAnimator(null);
        adapter = new AppAdapter();
        emptyAdapter = new EmptyAdapter();
        if (getResources().getBoolean(R.bool.wide_layout)) {
            bindOverview(findViewById(R.id.overview));
            bindHeader(findViewById(R.id.apps_header));
            list.setAdapter(new ConcatAdapter(adapter, emptyAdapter));
        } else {
            // Headers are recycler items so the whole phone page scrolls, even with large text.
            list.setAdapter(new ConcatAdapter(new HeaderAdapter(), adapter, emptyAdapter));
        }
        // Phone keeps the overview inside the list while the wide layout moves it
        // to a side column, so a restored scroll offset would point at a
        // different row after a rotation. Start from the top instead.
        list.scrollToPosition(0);
        settings.observe(observer);
        loadApps();
        main.postDelayed(() -> {
            waiting = false;
            renderOverview();
        }, 1800);
    }

    @Override protected void onResume() {
        super.onResume();
        settings.refresh();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle out) {
        out.putString("query", query);
        out.putBoolean("selected_only", selectedOnly);
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        settings.removeObserver(observer);
        main.removeCallbacksAndMessages(null);
        loader.shutdownNow();
        super.onDestroy();
    }

    private void bindOverview(View view) {
        overviewViews.add(view);
        MaterialSwitch global = view.findViewById(R.id.global_switch);
        global.setOnCheckedChangeListener((button, checked) -> {
            if (binding) return;
            if (!settings.ready() || settings.saving()) {
                renderOverview();
                return;
            }
            settings.setGlobal(checked);
        });
        view.findViewById(R.id.retry).setOnClickListener(v -> settings.refresh());
        renderOverview();
    }

    private void bindHeader(View view) {
        headerViews.add(view);
        TextInputEditText search = view.findViewById(R.id.search);
        search.setText(query);
        ChipGroup filters = view.findViewById(R.id.filter_group);
        filters.check(selectedOnly ? R.id.filter_selected : R.id.filter_all);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void afterTextChanged(Editable s) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                query = s.toString();
                rebuild();
            }
        });
        search.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_DONE) return false;
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(v.getWindowToken(), 0);
            v.clearFocus();
            return true;
        });
        filters.setOnCheckedStateChangeListener((group, ids) -> {
            selectedOnly = ids.contains(R.id.filter_selected);
            rebuild();
        });
        renderHeaders();
    }

    private void render() {
        if (isDestroyed()) return;
        Set<String> selected = settings.selected();
        if (!knownSelection.equals(selected)) {
            knownSelection = selected;
            boolean missing = selected.stream().anyMatch(pkg -> apps.stream().noneMatch(a -> a.pkg.equals(pkg)));
            if (!loading && missing) loadApps();
        }
        renderOverview();
        rebuild();
        if (settings.error() && !previouslyFailed) {
            Snackbar.make(root, R.string.save_error, Snackbar.LENGTH_LONG).show();
        }
        previouslyFailed = settings.error();
    }

    private void renderOverview() {
        binding = true;
        for (View view : overviewViews) {
            ((TextView) view.findViewById(R.id.selected_count)).setText(
                    getString(R.string.selected_count, settings.selected().size()));
            int title;
            int body;
            if (settings.saving()) {
                title = R.string.status_saving; body = R.string.status_saving_body;
            } else if (settings.error()) {
                title = R.string.status_failed; body = R.string.status_failed_body;
            } else if (settings.ready()) {
                title = R.string.status_ready; body = R.string.status_ready_body;
            } else if (waiting) {
                title = R.string.status_waiting; body = R.string.status_waiting_body;
            } else {
                title = R.string.status_offline; body = R.string.status_offline_body;
            }
            ((TextView) view.findViewById(R.id.status_title)).setText(title);
            ((TextView) view.findViewById(R.id.status_body)).setText(body);
            ImageView icon = view.findViewById(R.id.status_icon);
            icon.setImageResource(settings.ready() && !settings.error() ? R.drawable.ic_check_circle : R.drawable.ic_info);
            icon.setImageTintList(ColorStateList.valueOf(MaterialColors.getColor(view,
                    settings.ready() ? com.google.android.material.R.attr.colorPrimary : com.google.android.material.R.attr.colorOnSurfaceVariant)));
            MaterialButton retry = view.findViewById(R.id.retry);
            retry.setVisibility(!settings.saving() && (settings.error() || (!settings.ready() && !waiting)) ? View.VISIBLE : View.GONE);
            MaterialSwitch global = view.findViewById(R.id.global_switch);
            global.setChecked(settings.global());
            global.setEnabled(settings.ready() && !settings.saving());
            ((TextView) view.findViewById(R.id.global_description)).setText(settings.global()
                    ? R.string.global_active_body : R.string.global_body);
        }
        binding = false;
    }

    private void renderHeaders() {
        for (View view : headerViews) {
            ((Chip) view.findViewById(R.id.filter_selected)).setText(getString(R.string.filter_selected, settings.selected().size()));
            ((TextView) view.findViewById(R.id.result_count)).setText(loading ? getString(R.string.loading_apps)
                    : getString(R.string.result_count, visibleCount));
        }
    }

    private void loadApps() {
        int generation = ++loadGeneration;
        loading = true;
        Set<String> selected = settings.selected();
        loader.execute(() -> {
            PackageManager pm = getPackageManager();
            List<AppEntry> result = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
                ApplicationInfo app = ri.activityInfo.applicationInfo;
                if (app == null || app.packageName.equals(getPackageName()) || !seen.add(app.packageName)) continue;
                try {
                    result.add(new AppEntry(app.packageName, String.valueOf(app.loadLabel(pm)), app.loadIcon(pm), true));
                } catch (RuntimeException ignored) {
                    result.add(new AppEntry(app.packageName, app.packageName, pm.getDefaultActivityIcon(), true));
                }
            }
            for (String pkg : selected) {
                if (!seen.add(pkg)) continue;
                try {
                    ApplicationInfo app = pm.getApplicationInfo(pkg, 0);
                    result.add(new AppEntry(pkg, String.valueOf(app.loadLabel(pm)), app.loadIcon(pm), true));
                } catch (PackageManager.NameNotFoundException ignored) {
                    result.add(new AppEntry(pkg, pkg, pm.getDefaultActivityIcon(), false));
                }
            }
            Collator collator = Collator.getInstance(Locale.getDefault());
            result.sort((a, b) -> collator.compare(a.label, b.label));
            main.post(() -> {
                if (isDestroyed() || generation != loadGeneration) return;
                apps.clear();
                apps.addAll(result);
                loading = false;
                rebuild();
                if (!selected.containsAll(settings.selected())) loadApps();
            });
        });
    }

    private void rebuild() {
        if (adapter == null) return;
        String needle = query.trim().toLowerCase(Locale.ROOT);
        Set<String> selected = settings.selected();
        List<AppRow> rows = new ArrayList<>();
        for (AppEntry app : apps) {
            boolean checked = selected.contains(app.pkg);
            if (selectedOnly && !checked) continue;
            if (!needle.isEmpty() && !app.label.toLowerCase(Locale.ROOT).contains(needle)
                    && !app.pkg.toLowerCase(Locale.ROOT).contains(needle)) continue;
            rows.add(new AppRow(app, checked, settings.ready() && !settings.saving()));
        }
        visibleCount = rows.size();
        renderHeaders();
        adapter.submitList(rows, () -> emptyAdapter.update(adapter.getItemCount() == 0));
    }

    private final class HeaderAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemCount() { return 2; }
        @Override public int getItemViewType(int position) { return position; }
        @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            View view = LayoutInflater.from(parent.getContext()).inflate(type == 0 ? R.layout.settings_overview : R.layout.settings_apps_header, parent, false);
            RecyclerView.ViewHolder holder = new RecyclerView.ViewHolder(view) { };
            holder.setIsRecyclable(false);
            if (type == 0) bindOverview(view); else bindHeader(view);
            return holder;
        }
        @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) { }
    }

    private final class AppAdapter extends ListAdapter<AppRow, AppHolder> {
        AppAdapter() {
            super(new DiffUtil.ItemCallback<AppRow>() {
                @Override public boolean areItemsTheSame(@NonNull AppRow a, @NonNull AppRow b) { return a.app.pkg.equals(b.app.pkg); }
                @Override public boolean areContentsTheSame(@NonNull AppRow a, @NonNull AppRow b) {
                    // Icons are loaded with the app inventory, not changed by selection/filtering.
                    return a.app.label.equals(b.app.label) && a.app.installed == b.app.installed
                            && a.selected == b.selected && a.enabled == b.enabled;
                }
            });
            setStateRestorationPolicy(StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        }
        @NonNull @Override public AppHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new AppHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_app, parent, false));
        }
        @Override public void onBindViewHolder(@NonNull AppHolder holder, int position) { holder.bind(getItem(position)); }
    }

    private final class AppHolder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView icon;
        final TextView label;
        final TextView pkg;
        final MaterialCheckBox check;
        AppRow row;
        AppHolder(View view) {
            super(view);
            card = (MaterialCardView) view;
            icon = view.findViewById(R.id.app_icon);
            label = view.findViewById(R.id.app_label);
            pkg = view.findViewById(R.id.app_package);
            check = view.findViewById(R.id.app_checked);
            view.setOnClickListener(v -> {
                if (!settings.ready()) {
                    Snackbar.make(root, R.string.config_unavailable, Snackbar.LENGTH_LONG).show();
                } else if (!settings.saving()) {
                    settings.toggle(row.app.pkg);
                }
            });
            ViewCompat.setAccessibilityDelegate(view, new AccessibilityDelegateCompat() {
                @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfoCompat info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.CheckBox");
                    info.setCheckable(true);
                    info.setChecked(row != null && row.selected);
                }
            });
        }
        void bind(AppRow value) {
            row = value;
            label.setText(row.app.label);
            pkg.setText(row.app.installed ? row.app.pkg : getString(R.string.package_unavailable, row.app.pkg));
            icon.setImageDrawable(row.app.icon);
            check.setChecked(row.selected);
            check.setEnabled(row.enabled);
            card.setEnabled(row.enabled);
            card.setAlpha(row.enabled ? 1f : 0.55f);
            card.setContentDescription(getString(R.string.protect_app, row.app.label));
            card.setCardBackgroundColor(MaterialColors.getColor(card, row.selected
                    ? com.google.android.material.R.attr.colorSecondaryContainer : com.google.android.material.R.attr.colorSurfaceContainerLow));
        }
    }

    private final class EmptyAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        boolean visible;
        void update(boolean show) {
            if (visible != show) {
                visible = show;
                if (show) notifyItemInserted(0); else notifyItemRemoved(0);
            } else if (show) notifyItemChanged(0);
        }
        @Override public int getItemCount() { return visible ? 1 : 0; }
        @NonNull @Override public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_empty, parent, false)) { };
        }
        @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            View view = holder.itemView;
            view.findViewById(R.id.loading).setVisibility(loading ? View.VISIBLE : View.GONE);
            view.findViewById(R.id.empty_icon).setVisibility(loading ? View.GONE : View.VISIBLE);
            int title = !query.trim().isEmpty() ? R.string.empty_search_title : selectedOnly ? R.string.empty_selected_title : R.string.empty_apps_title;
            int body = !query.trim().isEmpty() ? R.string.empty_search_body : selectedOnly ? R.string.empty_selected_body : R.string.empty_apps_body;
            ((TextView) view.findViewById(R.id.empty_title)).setText(loading ? R.string.loading_apps : title);
            ((TextView) view.findViewById(R.id.empty_body)).setText(loading ? "" : getString(body));
        }
    }
}
