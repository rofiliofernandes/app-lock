package app.latchkey.applock;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.StatusBarManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Set-up, the app list and settings, all behind the lock. */
public class MainActivity extends Activity {
    private static final int PIN = 0, HOME = 1, SETTINGS = 2, TIMING = 3;
    /** Time allowed in system settings, after being sent there, before App Lock locks again. */
    private static final long ERRAND_MS = 120_000;
    private static final long[] DELAYS = {0, 15_000, 60_000, 300_000, LockEngine.UNTIL_SCREEN_OFF};
    private static final String[] DELAY_NAMES = {"Immediately", "After 15 seconds", "After 1 minute",
            "After 5 minutes", "When the screen turns off"};

    private static final class Entry {
        String pkg, label;
        Drawable icon;
        boolean lockedAtLoad;
    }

    private Prefs prefs;
    private int page = PIN;
    private boolean open;
    private AlertDialog dialog;
    /** During first set-up, whether the keypad (rather than the choice of lock) is showing. */
    private boolean onSetupPad;
    private long errandAt = -ERRAND_MS;
    private Unlocker unlocker;
    private List<Entry> apps;
    private boolean loadingApps;
    private final List<Entry> shown = new ArrayList<>();
    private Set<String> chosen;
    private String filter = "";
    private Adapter adapter;
    private LinearLayout titleRow, status;
    private EditText search;
    private TextView cancelSearch;
    private ListView list;
    private boolean searching;
    private TextView empty;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        Updater.schedule(this);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false); // keep the list of locked apps private
        if (!prefs.hasPin()) chooseKind();
    }

    @Override protected void onStart() {
        super.onStart();
        if (!prefs.hasPin()) return;
        boolean backFromErrand = SystemClock.elapsedRealtime() - errandAt < ERRAND_MS;
        if (!open || !backFromErrand) gate();
    }

    @Override protected void onResume() {
        super.onResume();
        errandAt = -ERRAND_MS;
        if (open && page == HOME) { // a permission may have just been granted
            GuardService.sync(this);
            refreshStatus();
            loadApps(); // apps may have been installed or removed
        }
    }

    @Override protected void onStop() {
        super.onStop();
        closeUnlocker();
        closeDialog(); // or it would still work on top of the lock screen
    }

    @Override public void onBackPressed() {
        if (open && page == HOME && searching) setSearching(false);
        else if (open && page == TIMING) settings();
        else if (open && page != HOME) home();
        else if (!prefs.hasPin() && onSetupPad) chooseKind();
        else super.onBackPressed();
    }

    // ---- Lock screens ----

    private LockPad lockPage() {
        page = PIN;
        onSetupPad = true;
        LockPad pad = new LockPad(this);
        setContentView(pad);
        getWindow().setStatusBarColor(getColor(R.color.ink));
        getWindow().setNavigationBarColor(getColor(R.color.ink));
        getWindow().getDecorView().setSystemUiVisibility(0);
        return pad;
    }

    private void normalPage(View v) {
        onSetupPad = false;
        hideKeyboard();
        setContentView(v);
        getWindow().setStatusBarColor(getColor(R.color.bg));
        getWindow().setNavigationBarColor(getColor(R.color.bg));
        boolean night = (getResources().getConfiguration().uiMode & 0x30) == 0x20;
        getWindow().getDecorView().setSystemUiVisibility(night ? 0
                : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10); // SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    /** Notifications say when protection is paused or an update needs a tap. */
    private void askToNotify() {
        String p = "android.permission.POST_NOTIFICATIONS";
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
            errandAt = SystemClock.elapsedRealtime();
            requestPermissions(new String[] {p}, 1);
        }
    }

    /** Picks PIN, password or pattern, then sets it. */
    private void chooseKind() {
        if (!allowed()) return;
        page = open ? SETTINGS : PIN;
        int side = Ui.dp(this, 12);
        LinearLayout col = Ui.column(this);
        col.setPadding(side, Ui.dp(this, 32), side, side);
        col.addView(inset(Ui.text(this, "Choose a backup lock", 28, R.color.text, true)));
        col.addView(inset(Ui.text(this, "Your fingerprint opens locked apps. If it fails 3 times, App Lock asks for this instead. "
                + "Write it down: it cannot be recovered.", 15, R.color.text_dim, false)), Ui.below(this, Ui.MATCH, Ui.WRAP, 6));
        for (final Kind k : Kind.values()) {
            add(col, choiceRow(k.title(), k.rule, new View.OnClickListener() {
                @Override public void onClick(View v) { chooseStep(lockPage(), k, k.rule); }
            }));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        normalPage(sv);
    }

    private void chooseStep(final LockPad pad, final Kind k, String note) {
        if (!allowed()) return;
        pad.show(k, null, "Create your " + k.word, note, new LockPad.OnSecret() {
            @Override public void entered(final String first) {
                pad.show(k, null, "Once more", "Repeat your " + k.word + " to confirm it.", new LockPad.OnSecret() {
                    @Override public void entered(String second) {
                        if (!second.equals(first)) {
                            chooseStep(pad, k, "Those two did not match. Start again.");
                            return;
                        }
                        if (!allowed()) return;
                        prefs.setSecret(k, PinHash.create(second));
                        open = true;
                        home();
                        askToNotify();
                    }
                });
            }
        });
    }

    private void closeDialog() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    /** Whether pages behind the lock may be shown: after unlocking, or before any lock exists. */
    private boolean allowed() { return open || !prefs.hasPin(); }

    private void gate() {
        open = false;
        closeDialog();
        LockPad pad = lockPage();
        unlocker = new Unlocker(this, pad, prefs, null, "Open App Lock", new Runnable() {
            @Override public void run() {
                if (open) return;
                open = true;
                closeUnlocker();
                home();
            }
        });
    }

    private void closeUnlocker() {
        if (unlocker != null) unlocker.close();
        unlocker = null;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && unlocker != null) unlocker.focused();
        if (focused && open && page == HOME) { // "Lock it" may have been tapped in the notification shade
            chosen = prefs.chosenApps();
            adapter.notifyDataSetChanged();
            refreshStatus();
        }
    }

    // ---- Home ----

    private void home() {
        if (!open) return;
        page = HOME;
        filter = "";
        chosen = prefs.chosenApps();
        GuardService.sync(this);
        int side = Ui.dp(this, 12);

        LinearLayout root = Ui.column(this);
        titleRow = Ui.row(this);
        titleRow.setPadding(Ui.dp(this, 24), Ui.dp(this, 28), Ui.dp(this, 12), Ui.dp(this, 12));
        TextView name = Ui.text(this, "App Lock", 32, R.color.text, true);
        titleRow.addView(name, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
        titleRow.addView(link("Settings", new View.OnClickListener() {
            @Override public void onClick(View v) { settings(); }
        }));
        root.addView(titleRow);

        LinearLayout searchRow = Ui.row(this);
        searchRow.setPadding(side, Ui.dp(this, 8), side, Ui.dp(this, 8));
        search = new EditText(this);
        search.setHint("Search apps");
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setTextColor(getColor(R.color.text));
        search.setHintTextColor(getColor(R.color.text_dim));
        search.setTextSize(16);
        search.setBackground(Ui.tile(this, R.color.card, 24));
        search.setPadding(Ui.dp(this, 24), 0, Ui.dp(this, 24), 0);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable e) {
                filter = e.toString();
                applyFilter();
            }
        });
        search.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean focused) {
                if (focused) setSearching(true);
            }
        });
        searchRow.addView(search, new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        cancelSearch = link("Cancel", new View.OnClickListener() {
            @Override public void onClick(View v) { setSearching(false); }
        });
        cancelSearch.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 12), 0);
        searchRow.addView(cancelSearch);
        root.addView(searchRow);

        // The cards scroll away with the list, and come back at the top of it.
        LinearLayout header = Ui.column(this);
        status = Ui.column(this);
        status.setPadding(0, 0, 0, Ui.dp(this, 12));
        header.addView(status);
        empty = Ui.text(this, "Loading your apps\u2026", 15, R.color.text_dim, false);
        empty.setGravity(Gravity.CENTER_HORIZONTAL);
        empty.setPadding(side, Ui.dp(this, 32), side, 0);
        header.addView(empty, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));

        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setPadding(side, 0, side, side);
        list.setClipToPadding(false);
        list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        list.addHeaderView(header, null, false);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                // id is the row number without the header, which has -1
                if (id >= 0 && id < shown.size()) toggle(shown.get((int) id));
            }
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {}
            @Override public void onScrollStateChanged(AbsListView v, int state) {
                if (state == SCROLL_STATE_TOUCH_SCROLL) hideKeyboard();
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(Ui.MATCH, 0, 1));
        root.setFocusableInTouchMode(true); // keeps the keyboard closed until search is tapped
        setSearching(false);
        normalPage(root);
        refreshStatus();
        if (apps != null) {
            sortApps(apps);
            applyFilter();
        }
        loadApps();
    }

    /** While searching, everything above the search box and the cards below it make room for apps. */
    private void setSearching(boolean on) {
        searching = on;
        int rest = on ? View.GONE : View.VISIBLE;
        titleRow.setVisibility(rest);
        status.setVisibility(rest);
        cancelSearch.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) return;
        if (search.length() > 0) search.setText("");
        search.clearFocus();
        hideKeyboard();
        list.setSelection(0);
    }

    private void hideKeyboard() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(getWindow().getDecorView().getWindowToken(), 0);
    }

    private void toggle(Entry e) {
        boolean on = !chosen.contains(e.pkg);
        prefs.setChosen(e.pkg, on);
        markKnown(e.pkg); // a choice has been made, so don't suggest it later
        if (on) chosen.add(e.pkg); else chosen.remove(e.pkg);
        GuardService.sync(this);
        adapter.notifyDataSetChanged();
        refreshStatus();
    }

    private void refreshStatus() {
        status.removeAllViews();
        if (!Perms.required(this)) {
            status.addView(inset(Ui.text(this, "Two permissions are needed before locking works.", 15, R.color.text_dim, false)));
            if (!Perms.usage(this)) {
                step("Usage access", "Shows App Lock which app was just opened.",
                        new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            }
            if (!Perms.overlay(this)) {
                step("Display over other apps", "Lets the lock screen cover a locked app.",
                        new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, self()));
            }
            greyedOutHelp();
            return;
        }
        final boolean on = prefs.enabled();
        int n = lockedCount();
        String count = n == 0 ? "Pick apps below to lock them." : n == 1 ? "1 app locked" : n + " apps locked";
        LinearLayout card = switchRow(on ? "Protection is on" : "Protection is off",
                on ? count : "Locked apps open freely.", on, new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.setEnabled(!on);
                GuardService.sync(MainActivity.this);
                refreshStatus();
            }
        });
        status.addView(card, Ui.below(this, Ui.MATCH, Ui.WRAP, 4));
        if (!on) return;
        suggestNewApp();
        if (!Perms.battery(this)) {
            step("Keep it running", "Stops the phone from closing App Lock to save battery.",
                    new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, self()));
        }
        if (prefs.askAboutNewApps() && !getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            step("Allow notifications", "So App Lock can ask about apps you install.",
                    new Intent("android.settings.APP_NOTIFICATION_SETTINGS")
                            .putExtra("android.provider.extra.APP_PACKAGE", getPackageName()));
        }
        if (!Updater.allowed(this)) {
            step("Automatic updates", "Lets App Lock install its own new versions.",
                    new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, self()));
        }
    }

    private void greyedOutHelp() {
        if (Build.VERSION.SDK_INT < 33) return;
        step("Switch greyed out?", "In App info tap \u22EE, then Allow restricted settings.",
                new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, self()));
    }

    /** Locked apps on this phone. Removed ones stay chosen, so they are locked again if reinstalled. */
    private int lockedCount() {
        if (apps == null) return chosen.size();
        int n = 0;
        for (Entry e : apps) if (chosen.contains(e.pkg)) n++;
        return n;
    }

    private Uri self() { return Uri.parse("package:" + getPackageName()); }

    private void step(String title, String why, final Intent target) {
        LinearLayout r = card();
        r.addView(Ui.labels(this, title, why));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP);
        p.setMarginStart(Ui.dp(this, 12));
        r.addView(Ui.button(this, "Open", new View.OnClickListener() {
            @Override public void onClick(View v) { errand(target); }
        }), p);
        status.addView(r, Ui.below(this, Ui.MATCH, Ui.WRAP, 8));
    }

    private void errand(Intent i) {
        errandAt = SystemClock.elapsedRealtime();
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            errandAt = -ERRAND_MS;
            Toast.makeText(this, "This phone has no such page. Look for it in Settings.", Toast.LENGTH_LONG).show();
        }
    }

    /** Reads the installed apps again. The list on screen only changes if they did. */
    private void loadApps() {
        if (loadingApps) return;
        loadingApps = true;
        final Map<String, Entry> known = new HashMap<>();
        if (apps != null) for (Entry e : apps) known.put(e.pkg, e);
        new Thread() {
            @Override public void run() {
                PackageManager pm = getPackageManager();
                final Map<String, Entry> found = new HashMap<>();
                for (ResolveInfo r : pm.queryIntentActivities(
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                    String pkg = r.activityInfo.packageName;
                    if (pkg.equals(getPackageName()) || found.containsKey(pkg)) continue;
                    Entry e = known.get(pkg);
                    if (e == null) {
                        e = new Entry();
                        e.pkg = pkg;
                        e.label = r.activityInfo.applicationInfo.loadLabel(pm).toString();
                        e.icon = r.activityInfo.applicationInfo.loadIcon(pm);
                    }
                    found.put(pkg, e);
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        loadingApps = false;
                        rememberApps(found.keySet());
                        if (apps != null && found.keySet().equals(known.keySet())) return;
                        List<Entry> all = new ArrayList<>(found.values());
                        sortApps(all);
                        apps = all;
                        applyFilter();
                        if (page == HOME) refreshStatus();
                    }
                });
            }
        }.start();
    }

    private void rememberApps(Set<String> installed) {
        Set<String> known = prefs.knownApps();
        if (known == null || !prefs.askAboutNewApps()) {
            known = installed; // nothing counts as new
        } else {
            known.retainAll(installed); // an app that comes back counts as new
        }
        prefs.setKnownApps(known);
    }

    /** Offers one newly installed app at a time. */
    private void suggestNewApp() {
        Set<String> known = prefs.knownApps();
        if (apps == null || known == null || !prefs.askAboutNewApps()) return;
        Set<String> installed = new HashSet<>();
        for (Entry e : apps) installed.add(e.pkg);
        Set<String> fresh = NewApps.unanswered(installed, known, chosen);
        for (final Entry e : apps) {
            if (!fresh.contains(e.pkg)) continue;
            LinearLayout r = card();
            r.addView(Ui.labels(this, "Lock " + e.label + " too?", fresh.size() == 1 ? "Newly installed."
                    : "Newly installed, with " + (fresh.size() - 1) + " more."));
            r.addView(link("No", new View.OnClickListener() {
                @Override public void onClick(View v) { answer(e, false); }
            }));
            r.addView(Ui.button(this, "Lock", new View.OnClickListener() {
                @Override public void onClick(View v) { answer(e, true); }
            }));
            status.addView(r, Ui.below(this, Ui.MATCH, Ui.WRAP, 8));
            return;
        }
    }

    private void markKnown(String pkg) {
        Set<String> known = prefs.knownApps();
        if (known != null && known.add(pkg)) prefs.setKnownApps(known);
        NewApps.dismiss(this, pkg);
    }

    private void answer(Entry e, boolean lock) {
        markKnown(e.pkg);
        if (lock && !chosen.contains(e.pkg)) toggle(e); else refreshStatus();
    }

    /** Locked apps first, then by name. Only on load, so rows don't jump when tapped. */
    private void sortApps(List<Entry> list) {
        for (Entry e : list) e.lockedAtLoad = chosen.contains(e.pkg);
        final Collator names = Collator.getInstance();
        Collections.sort(list, new Comparator<Entry>() {
            @Override public int compare(Entry a, Entry b) {
                if (a.lockedAtLoad != b.lockedAtLoad) return a.lockedAtLoad ? -1 : 1;
                return names.compare(a.label, b.label);
            }
        });
    }

    private void applyFilter() {
        if (apps == null || adapter == null) return;
        shown.clear();
        String f = filter.trim().toLowerCase(Locale.getDefault());
        for (Entry e : apps) {
            if (e.label.toLowerCase(Locale.getDefault()).contains(f)) shown.add(e);
        }
        empty.setText("No app matches \u201C" + filter.trim() + "\u201D");
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int i, View v, ViewGroup parent) {
            MainActivity c = MainActivity.this;
            if (v == null) {
                LinearLayout r = Ui.row(c);
                r.setMinimumHeight(Ui.dp(c, 64));
                r.setPadding(Ui.dp(c, 24), 0, Ui.dp(c, 20), 0);
                r.addView(new ImageView(c), new LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)));
                TextView t = Ui.text(c, "", 16, R.color.text, false);
                t.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 12), 0);
                r.addView(t, new LinearLayout.LayoutParams(0, Ui.WRAP, 1));
                r.addView(Ui.indicator(c));
                v = r;
            }
            Entry e = shown.get(i);
            LinearLayout r = (LinearLayout) v;
            // Together the rows form one card: only its first and last rows have rounded corners.
            float top = i == 0 ? Ui.dp(c, 26) : 0, end = i == shown.size() - 1 ? Ui.dp(c, 26) : 0;
            GradientDrawable part = new GradientDrawable();
            part.setColor(getColor(R.color.card));
            part.setCornerRadii(new float[] {top, top, top, top, end, end, end, end});
            r.setBackground(part);
            ((ImageView) r.getChildAt(0)).setImageDrawable(e.icon);
            ((TextView) r.getChildAt(1)).setText(e.label);
            Switch s = (Switch) r.getChildAt(2);
            s.setChecked(chosen.contains(e.pkg));
            s.jumpDrawablesToCurrentState();
            return v;
        }
    }

    // ---- Settings ----

    private void settings() {
        if (!open) return;
        page = SETTINGS;
        int side = Ui.dp(this, 12);
        LinearLayout col = Ui.column(this);
        col.setPadding(side, Ui.dp(this, 12), side, side);
        TextView back = link("\u2190 Apps", new View.OnClickListener() {
            @Override public void onClick(View v) { home(); }
        });
        back.setPadding(side, 0, side, 0);
        col.addView(back, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        col.addView(inset(Ui.text(this, "Settings", 32, R.color.text, true)), Ui.below(this, Ui.WRAP, Ui.WRAP, 4));

        add(col, choiceRow("Lock again", DELAY_NAMES[delayIndex(prefs.relockDelay())], new View.OnClickListener() {
            @Override public void onClick(View v) { pickDelay(); }
        }));
        add(col, choiceRow("Timing for each app", "Give some apps more or less time than the rest.", new View.OnClickListener() {
            @Override public void onClick(View v) { timing(); }
        }));
        add(col, choiceRow("Lock now button", "Add it to Quick Settings to lock every app with one tap.", new View.OnClickListener() {
            @Override public void onClick(View v) { addTile(); }
        }));
        if (Biometric.available(this)) {
            final boolean f = prefs.fingerprint();
            add(col, switchRow("Fingerprint first", "After 3 failed tries, asks for your " + prefs.kind().word + ".", f, new View.OnClickListener() {
                @Override public void onClick(View v) { prefs.setFingerprint(!f); settings(); }
            }));
        }
        final boolean n = prefs.askAboutNewApps();
        add(col, switchRow("Ask about new apps", "Offers to lock each app you install.", n, new View.OnClickListener() {
            @Override public void onClick(View v) { prefs.setAskAboutNewApps(!n); settings(); }
        }));
        final boolean g = prefs.guardUninstall();
        add(col, switchRow("Guard against removal", "Locks Settings and the uninstall screen.", g,
                new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (g) setGuard(false); else confirmGuard();
            }
        }));
        add(col, choiceRow("Backup lock", prefs.kind().title() + ". Tap to change it.", new View.OnClickListener() {
            @Override public void onClick(View v) { changeLock(); }
        }));
        add(col, choiceRow("Updates", "Version " + version() + ". Installs new versions by itself. Tap to check now.",
                new View.OnClickListener() {
            @Override public void onClick(View v) { checkForUpdate(); }
        }));
        TextView note = Ui.text(this, "No ads. The internet is used only to fetch updates from GitHub. Your lock and app list stay on this phone.",
                14, R.color.text_dim, false);
        col.addView(inset(note), Ui.below(this, Ui.MATCH, Ui.WRAP, 20));

        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        normalPage(sv);
    }

    /** Adds a row. Rows that follow each other share one rounded card, with a line between them. */
    private void add(LinearLayout col, View row) {
        View last = col.getChildAt(col.getChildCount() - 1);
        LinearLayout group;
        if (last != null && "group".equals(last.getTag())) {
            group = (LinearLayout) last;
            View line = new View(this);
            line.setBackgroundColor(getColor(R.color.line));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.MATCH, Math.max(1, Ui.dp(this, .75f)));
            p.setMarginStart(Ui.dp(this, 24));
            p.setMarginEnd(Ui.dp(this, 24));
            group.addView(line, p);
        } else {
            group = Ui.column(this);
            group.setTag("group");
            group.setBackground(Ui.tile(this, R.color.card, 26));
            group.setClipToOutline(true);
            col.addView(group, Ui.below(this, Ui.MATCH, Ui.WRAP, 16));
        }
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30808080), null, new ColorDrawable(-1)));
        group.addView(row, new LinearLayout.LayoutParams(Ui.MATCH, Ui.WRAP));
    }

    private void setGuard(boolean on) {
        prefs.setGuardUninstall(on);
        GuardService.sync(this);
        settings();
    }

    private void confirmGuard() {
        closeDialog();
        dialog = new AlertDialog.Builder(this)
                .setTitle("Guard against removal?")
                .setMessage("If your fingerprint stops working and you forget your " + prefs.kind().word + ", you will have to restart the phone in safe mode to uninstall App Lock.")
                .setPositiveButton("Turn on", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { setGuard(true); }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private void checkForUpdate() {
        Toast.makeText(this, "Checking for an update\u2026", Toast.LENGTH_SHORT).show();
        new Thread() {
            @Override public void run() {
                final int result = Updater.run(getApplicationContext(), true);
                runOnUiThread(new Runnable() {
                    @Override public void run() { showUpdateResult(result); }
                });
            }
        }.start();
    }

    private void showUpdateResult(int result) {
        if (result == Updater.NEEDS_PERMISSION) {
            Toast.makeText(this, "Allow App Lock to install apps, then check again.", Toast.LENGTH_LONG).show();
            errand(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, self()));
            return;
        }
        String s = result == Updater.INSTALLING ? "Installing the new version\u2026"
                : result == Updater.UP_TO_DATE ? "You have the latest version."
                : result == Updater.NOTHING_PUBLISHED ? "No versions have been published on GitHub yet."
                : "Couldn't reach GitHub. Check your connection and try again.";
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private static int delayIndex(long d) {
        for (int i = 0; i < DELAYS.length; i++) if (DELAYS[i] == d) return i;
        return 0;
    }

    private void pickDelay() {
        closeDialog();
        dialog = new AlertDialog.Builder(this)
                .setTitle("Lock again")
                .setSingleChoiceItems(DELAY_NAMES, delayIndex(prefs.relockDelay()), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        prefs.setRelockDelay(DELAYS[which]);
                        GuardService.sync(MainActivity.this);
                        d.dismiss();
                        settings();
                    }
                })
                .show();
    }

    /** Lists the locked apps with the delay each one uses. */
    private void timing() {
        if (!open) return;
        page = TIMING;
        int side = Ui.dp(this, 12);
        LinearLayout col = Ui.column(this);
        col.setPadding(side, Ui.dp(this, 12), side, side);
        TextView back = link("\u2190 Settings", new View.OnClickListener() {
            @Override public void onClick(View v) { settings(); }
        });
        back.setPadding(side, 0, side, 0);
        col.addView(back, new LinearLayout.LayoutParams(Ui.WRAP, Ui.WRAP));
        col.addView(inset(Ui.text(this, "Timing for each app", 32, R.color.text, true)), Ui.below(this, Ui.WRAP, Ui.WRAP, 4));

        Map<String, Long> own = prefs.ownDelays();
        String general = DELAY_NAMES[delayIndex(prefs.relockDelay())];
        boolean any = false;
        if (apps != null) {
            for (final Entry e : apps) {
                if (!chosen.contains(e.pkg)) continue;
                any = true;
                Long d = own.get(e.pkg);
                LinearLayout r = choiceRow(e.label, d == null ? general + " (same as the rest)" : DELAY_NAMES[delayIndex(d)],
                        new View.OnClickListener() {
                    @Override public void onClick(View v) { pickOwnDelay(e); }
                });
                ImageView icon = new ImageView(this);
                icon.setImageDrawable(e.icon);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
                p.setMarginEnd(Ui.dp(this, 16));
                r.addView(icon, 0, p);
                add(col, r);
            }
        }
        if (!any) {
            col.addView(Ui.text(this, "Lock an app first, then set its timing here.", 15, R.color.text_dim, false),
                    Ui.below(this, Ui.MATCH, Ui.WRAP, 16));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(col);
        normalPage(sv);
    }

    private void pickOwnDelay(final Entry e) {
        String[] names = new String[DELAY_NAMES.length + 1];
        names[0] = "Same as the rest";
        System.arraycopy(DELAY_NAMES, 0, names, 1, DELAY_NAMES.length);
        Long d = prefs.ownDelays().get(e.pkg);
        closeDialog();
        dialog = new AlertDialog.Builder(this)
                .setTitle("Lock " + e.label + " again")
                .setSingleChoiceItems(names, d == null ? 0 : delayIndex(d) + 1, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        prefs.setOwnDelay(e.pkg, which == 0 ? null : DELAYS[which - 1]);
                        GuardService.sync(MainActivity.this);
                        dialog.dismiss();
                        timing();
                    }
                })
                .show();
    }

    private void addTile() {
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(this, "Swipe down twice, tap the pencil, then drag Lock now into place.", Toast.LENGTH_LONG).show();
            return;
        }
        getSystemService(StatusBarManager.class).requestAddTileService(
                new ComponentName(this, LockNowTile.class), getString(R.string.lock_now),
                Icon.createWithResource(this, R.drawable.ic_keyhole), getMainExecutor(), new Consumer<Integer>() {
                    @Override public void accept(Integer result) {
                        // 1 = already there, 2 = added
                        if (result == 1 || result == 2) {
                            Toast.makeText(MainActivity.this, "Lock now is in Quick Settings.", Toast.LENGTH_LONG).show();
                        }
                    }
                });
    }

    private void changeLock() {
        Kind k = prefs.kind();
        lockPage().verify(null, "Current " + k.word, k.ask, prefs, new Runnable() {
            @Override public void run() { chooseKind(); }
        });
    }

    // ---- Shared pieces ----

    private TextView link(String s, View.OnClickListener l) {
        TextView t = Ui.text(this, s, 16, R.color.accent, true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(Ui.dp(this, 48));
        t.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        t.setOnClickListener(l);
        return t;
    }

    /** Lines text outside the cards up with the text inside them. */
    private TextView inset(TextView t) {
        t.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        return t;
    }

    private LinearLayout card() {
        LinearLayout r = Ui.row(this);
        r.setPadding(Ui.dp(this, 24), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16));
        r.setBackground(Ui.pressable(this, R.color.card, 26));
        return r;
    }

    private LinearLayout choiceRow(String title, String detail, View.OnClickListener l) {
        LinearLayout r = card();
        r.addView(Ui.labels(this, title, detail));
        r.setOnClickListener(l);
        return r;
    }

    private LinearLayout switchRow(String title, String detail, boolean on, View.OnClickListener l) {
        LinearLayout r = choiceRow(title, detail, l);
        Switch s = Ui.indicator(this);
        s.setChecked(on);
        r.addView(s);
        return r;
    }
}
