// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.castorifet.sukidroid;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * SukiDroid's own settings, which the settings' Device page opens (SettingsActivity): iOS's
 * Liquid Glass design (FeatureFlags), the rootful jailbreak (Jailbreak) and what its boots did,
 * and GiOS's iPhone (Gestalt). In the app's pink (Palette).
 */
public final class SukiSettingsActivity extends Activity {
    private enum Page { MAIN, JAILBREAK, LOG }

    /** The colours (Palette): pink, pink in the dark, or the classic black. */
    private Palette pal;

    private Page page = Page.MAIN;
    private TextView back, title;
    private LinearLayout body;
    private ScrollView scroll;
    private TextView jailbreakDetail;
    /** What the jailbreak's work running now says (Jailbreak.busy), kept over the pages. */
    private static volatile String jailbreakStatus;

    @Override
    protected void onCreate(Bundle saved) {
        pal = Palette.apply(this);
        super.onCreate(saved);
        pal.bars(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pal.background);
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(12), dp(16), dp(4));
        back = new TextView(this);
        back.setText("‹");
        back.setTextSize(34);
        back.setTextColor(pal.accent);
        back.setPadding(dp(8), 0, dp(12), dp(4));
        back.setOnClickListener(v -> goBack());
        bar.addView(back);
        title = new TextView(this);
        title.setTextSize(28);
        title.setTextColor(pal.text);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        bar.addView(title);
        root.addView(bar);

        scroll = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);

        if (saved != null) {
            page = Page.valueOf(saved.getString("page", Page.MAIN.name()));
        }
        if (Build.VERSION.SDK_INT >= 33) takeBack();
        render();
    }


    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("page", page.name());
    }

    @android.annotation.TargetApi(33)
    private void takeBack() {
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {  // before Android 13
        goBack();
    }

    private void goBack() {
        switch (page) {
            case MAIN: finish(); return;
            case LOG: go(Page.JAILBREAK); return;
            default: go(Page.MAIN);
        }
    }

    private void go(Page p) {
        page = p;
        render();
        scroll.scrollTo(0, 0);
    }

    private void render() {
        body.removeAllViews();
        jailbreakDetail = null;
        switch (page) {
            case MAIN: main(); break;
            case JAILBREAK: jailbreak(); break;
            case LOG: log(); break;
        }
    }

    // ---- the pages ----

    private void main() {
        title.setText(R.string.app_name);
        Device d = Device.current(this);
        LinearLayout g = group(getString(R.string.settings_ios));
        if (d == Device.PHONE || d == Device.PHONE_26) {
            boolean off = FeatureFlags.solariumOff(this);
            toggle(g, getString(R.string.settings_solarium),
                    getString(off ? R.string.settings_solarium_off : R.string.settings_solarium_on), !off, on -> {
                        FeatureFlags.setSolariumOff(this, !on);
                        go(Page.MAIN);
                        offerRestart();
                    });
        }
        row(g, getString(R.string.settings_jailbreak), jailbreakSummary(), v -> go(Page.JAILBREAK));
        if (d == Device.GIOS)  // GiOS alone answers as another iPhone
            row(g, getString(R.string.settings_gestalt), Gestalt.current(this).name, v -> chooseGestalt());
    }

    /** A rootful jailbreak with Procursus's bootstrap (Jailbreak). */
    private void jailbreak() {
        title.setText(R.string.settings_jailbreak);
        paragraph(getString(R.string.jailbreak_intro));
        boolean installed = Jailbreak.installed(this);
        LinearLayout g = group(getString(R.string.jailbreak_status));
        jailbreakDetail = info(g, getString(R.string.jailbreak_state), jailbreakState(installed));
        if (Jailbreak.busy() && jailbreakStatus != null) {
            jailbreakDetail.setText(jailbreakStatus);
            jailbreakDetail.setTextColor(pal.accent);
        }
        info(g, getString(R.string.jailbreak_bootstrap), "Procursus · iphoneos-arm64/1700 · rootful");
        g = group(getString(R.string.jailbreak_options));
        Jailbreak.Manager manager = manager();
        row(g, getString(R.string.jailbreak_manager), managerName(manager), v -> chooseManager());
        g = group(null);
        if (!installed) {
            action(g, getString(R.string.jailbreak_install), getString(R.string.jailbreak_install_detail), pal.accent,
                    v -> confirmInstall());
        } else {
            if (manager != Jailbreak.Manager.NONE)
                action(g, getString(R.string.jailbreak_queue, manager.title), getString(R.string.jailbreak_queue_detail),
                        pal.accent, v -> queue(manager, null));
            row(g, getString(R.string.jailbreak_password), getString(R.string.jailbreak_password_detail), v -> changePassword());
            row(g, getString(R.string.jailbreak_log), getString(R.string.jailbreak_log_detail), v -> go(Page.LOG));
            action(g, getString(R.string.jailbreak_remove), getString(R.string.jailbreak_remove_detail), pal.error,
                    v -> confirmRemove());
        }
        paragraph(getString(R.string.jailbreak_ssh));
        paragraph(getString(R.string.jailbreak_warning));
    }

    private String jailbreakState(boolean installed) {
        if (!installed) return getString(R.string.jailbreak_none);
        long at = Jailbreak.installedAt(this);
        String state = getString(R.string.jailbreak_installed, at == 0 ? "?" :
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT)
                        .format(new java.util.Date(at)));
        String pending = Jailbreak.pending(this);
        return pending == null ? state : state + "\n" + getString(R.string.jailbreak_pending, pending);
    }

    /** On the main page: what the jailbreak is now. */
    private String jailbreakSummary() {
        if (Jailbreak.busy() && jailbreakStatus != null) return jailbreakStatus;
        return getString(Jailbreak.installed(this) ? R.string.jailbreak_summary_on : R.string.jailbreak_summary_off);
    }

    private Jailbreak.Manager manager() {
        String name = getSharedPreferences("jailbreak", MODE_PRIVATE).getString("manager", Jailbreak.Manager.SILEO.name());
        try {
            return Jailbreak.Manager.valueOf(name);
        } catch (IllegalArgumentException e) {
            return Jailbreak.Manager.SILEO;
        }
    }

    private String managerName(Jailbreak.Manager m) {
        return m.title != null ? m.title : getString(R.string.jailbreak_manager_none);
    }

    private void chooseManager() {
        Jailbreak.Manager[] all = Jailbreak.Manager.values();
        String[] names = new String[all.length];
        for (int i = 0; i < all.length; i++) names[i] = managerName(all[i]);
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.jailbreak_manager)
                .setSingleChoiceItems(names, manager().ordinal(), (d, which) -> {
                    d.dismiss();
                    getSharedPreferences("jailbreak", MODE_PRIVATE).edit().putString("manager", all[which].name()).apply();
                    go(Page.JAILBREAK);
                })
                .show();
    }

    private android.widget.EditText passwordField(String value) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setSingleLine();
        e.setText(value);
        e.setSelectAllOnFocus(true);
        return e;
    }

    private android.widget.FrameLayout padded(View v) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        f.setPadding(dp(24), dp(8), dp(24), 0);
        f.addView(v);
        return f;
    }

    private boolean jailbreakIdle() {
        if (!Jailbreak.busy()) return true;
        android.widget.Toast.makeText(this, R.string.jailbreak_busy, android.widget.Toast.LENGTH_SHORT).show();
        return false;
    }

    private void confirmInstall() {
        if (!jailbreakIdle()) return;
        Jailbreak.Manager manager = manager();
        android.widget.EditText pw = passwordField(Jailbreak.DEFAULT_PASSWORD);
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.jailbreak_install_title)
                .setMessage(getString(R.string.jailbreak_install_message, managerName(manager)))
                .setView(padded(pw))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.jailbreak_install, (d, which) -> {
                    String password = pw.getText().toString();
                    if (password.isEmpty() || password.contains("\n")) password = Jailbreak.DEFAULT_PASSWORD;
                    final String chosen = password;
                    work(R.string.jailbreak_done_title, getString(R.string.jailbreak_done, managerName(manager)),
                            (app, p) -> Jailbreak.install(app, manager, chosen, p));
                })
                .show();
    }

    private void queue(Jailbreak.Manager manager, String password) {
        if (!jailbreakIdle()) return;
        work(R.string.jailbreak_queued_title, getString(R.string.jailbreak_queued),
                (app, p) -> Jailbreak.queue(app, manager, password));
    }

    private void changePassword() {
        android.widget.EditText pw = passwordField("");
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.jailbreak_password)
                .setMessage(R.string.jailbreak_password_message)
                .setView(padded(pw))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    String password = pw.getText().toString();
                    if (!password.isEmpty() && !password.contains("\n")) queue(null, password);
                })
                .show();
    }

    private void confirmRemove() {
        if (!jailbreakIdle()) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.jailbreak_remove_title)
                .setMessage(R.string.jailbreak_remove_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.jailbreak_remove, (d, which) ->
                        work(R.string.jailbreak_removed_title, getString(R.string.jailbreak_removed),
                                (app, p) -> Jailbreak.remove(app, p)))
                .show();
    }

    private interface JailbreakWork {
        void run(android.content.Context app, Jailbreak.Progress p) throws IOException;
    }

    /**
     * Runs a jailbreak's work on a thread of its own, its steps on the page as they come, then
     * says how it went, offering to start iOS where it went well.
     */
    private void work(int doneTitle, String done, JailbreakWork w) {
        final android.content.Context app = getApplicationContext();
        jailbreakStatus = getString(R.string.jailbreak_step_start);
        go(Page.JAILBREAK);
        new Thread(() -> {
            String error = null;
            try {
                w.run(app, (step, percent) -> {
                    String status = app.getString(step) + (percent >= 0 ? " " + percent + "%" : "");
                    if (status.equals(jailbreakStatus)) return;
                    jailbreakStatus = status;
                    runOnUiThread(() -> {
                        if (jailbreakDetail != null) {
                            jailbreakDetail.setText(status);
                            jailbreakDetail.setTextColor(pal.accent);
                        }
                    });
                });
            } catch (IOException | RuntimeException e) {
                error = String.valueOf(e.getMessage());
            }
            final String err = error;
            jailbreakStatus = null;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (page == Page.JAILBREAK || page == Page.MAIN) render();
                android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(this);
                if (err != null) {
                    b.setTitle(R.string.jailbreak_failed_title).setMessage(err).setPositiveButton(android.R.string.ok, null);
                } else {
                    b.setTitle(doneTitle).setMessage(done)
                            .setNegativeButton(R.string.restart_later, null)
                            .setPositiveButton(R.string.restart_now, (d, which) -> restartIos());
                }
                b.show();
            });
        }, "jailbreak").start();
    }

    /** What the jailbroken system's boots did (idroid-jbinit's log). */
    private void log() {
        title.setText(R.string.jailbreak_log);
        String log = Jailbreak.log(this);
        TextView t = label(body, log != null && !log.isEmpty() ? log : getString(R.string.jailbreak_log_none), 12, pal.text);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
    }

    /**
     * GiOS's iPhone (Gestalt): the 24 from iPhone XR to iPhone 15 Pro Max. fwprep makes the
     * root that iPhone's, which holds from iOS's next start.
     */
    private void chooseGestalt() {
        Gestalt.Model now = Gestalt.current(this);
        String[] names = new String[Gestalt.MODELS.length];
        int at = 0;
        for (int i = 0; i < names.length; i++) {
            Gestalt.Model m = Gestalt.MODELS[i];
            names[i] = m.name + "  ·  " + m.width + " × " + m.height + " @" + m.scale + "x";
            if (m == now) at = i;
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.settings_gestalt)
                .setSingleChoiceItems(names, at, (d, which) -> {
                    d.dismiss();
                    Gestalt.Model m = Gestalt.MODELS[which];
                    if (m == now) return;
                    final android.content.Context app = getApplicationContext();
                    new Thread(() -> {
                        String error = null;
                        try {
                            Gestalt.choose(app, m);
                        } catch (java.io.IOException e) {
                            error = e.getMessage();
                        }
                        final String why = error;
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            if (why != null) {
                                android.widget.Toast.makeText(this, getString(R.string.gestalt_failed, why),
                                        android.widget.Toast.LENGTH_LONG).show();
                                return;
                            }
                            go(Page.MAIN);
                            offerRestart();
                        });
                    }, "gestalt").start();
                })
                .show();
    }

    /** A setting that holds from iOS's next start: offered now. */
    private void offerRestart() {
        new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.restart_title)
                .setMessage(R.string.restart_detail)
                .setNegativeButton(R.string.restart_later, null)
                .setPositiveButton(R.string.restart_now, (d, which) -> restartIos())
                .show();
    }

    /** Powers iOS off, and opens the app again, which boots it with what the settings say now. */
    private void restartIos() {
        if (!jailbreakIdle()) return;
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            Kernel.shutdown();
            runOnUiThread(() -> {
                startActivity(new android.content.Intent(app, MainActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                                | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK));
                finish();
            });
        }, "restart").start();
    }




    // ---- the pieces ----

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private TextView label(LinearLayout parent, CharSequence s, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.15f);
        parent.addView(t);
        return t;
    }

    private void paragraph(CharSequence s) {
        TextView t = label(body, s, 14, pal.secondary);
        t.setPadding(dp(4), dp(16), dp(4), 0);
    }

    /** A card of rows, with a heading above it if one is given. */
    private LinearLayout group(String heading) {
        if (heading != null) {
            TextView h = label(body, heading.toUpperCase(java.util.Locale.getDefault()), 13, pal.secondary);
            h.setPadding(dp(16), dp(24), dp(16), 0);
        }
        LinearLayout g = new LinearLayout(this);
        g.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.card);
        bg.setCornerRadius(dp(pal.corner));
        g.setBackground(bg);
        g.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(heading != null ? 8 : 20);
        body.addView(g, lp);
        return g;
    }

    /** A row of a card: its label, a line under it if given (returned, to change), and a chevron. */
    private TextView row(LinearLayout group, String label, String detail, View.OnClickListener click) {
        Row r = row(group, label, detail, pal.text, click);
        trailing(r.view, "›", 22, pal.secondary);
        return r.detail;
    }

    /** A row that does something at once (its label in `color`), without a chevron. */
    private TextView action(LinearLayout group, String label, String detail, int color, View.OnClickListener click) {
        return row(group, label, detail, color, click).detail;
    }

    /** A row that only says (no tap). */
    private TextView info(LinearLayout group, String label, String detail) {
        Row r = row(group, label, detail, pal.text, null);
        r.view.setClickable(false);
        r.view.setBackground(null);
        return r.detail;
    }

    /** One of a card's choices: a check mark at the chosen one. */
    private void choice(LinearLayout group, String label, String detail, boolean chosen, View.OnClickListener click) {
        Row r = row(group, label, detail, pal.text, click);
        trailing(r.view, chosen ? "✓" : "", 20, pal.accent);
    }

    /** A row with a switch. */
    private void toggle(LinearLayout group, String label, String detail, boolean on,
                        java.util.function.Consumer<Boolean> changed) {
        android.widget.Switch sw = new android.widget.Switch(this);
        sw.setChecked(on);
        Row r = row(group, label, detail, pal.text, v -> sw.toggle());
        r.view.addView(sw);
        sw.setOnCheckedChangeListener((button, checked) -> changed.accept(checked));
    }

    private static final class Row {
        final LinearLayout view;
        final TextView detail;

        Row(LinearLayout view, TextView detail) {
            this.view = view;
            this.detail = detail;
        }
    }

    private Row row(LinearLayout group, String label, String detail, int color, View.OnClickListener click) {
        if (group.getChildCount() > 0) {
            View line = new View(this);
            line.setBackgroundColor(pal.line);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1);
            lp.leftMargin = dp(16);
            group.addView(line, lp);
        }
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), dp(12), dp(12), dp(12));
        r.setMinimumHeight(dp(52));
        r.setBackground(ripple());
        r.setOnClickListener(click);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        label(texts, label, 17, color);
        TextView d = detail != null ? label(texts, detail, 13, pal.secondary) : null;
        r.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        group.addView(r);
        return new Row(r, d);
    }

    private void trailing(LinearLayout row, String mark, float sp, int color) {
        TextView t = new TextView(this);
        t.setText(mark);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setPadding(dp(8), 0, 0, dp(2));
        row.addView(t);
    }

    private Drawable ripple() {
        return new RippleDrawable(android.content.res.ColorStateList.valueOf(pal.ripple), null,
                new android.graphics.drawable.ColorDrawable(Color.WHITE));
    }
}
