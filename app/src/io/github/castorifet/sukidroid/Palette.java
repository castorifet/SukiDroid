// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.castorifet.sukidroid;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Build;
import android.view.View;
import android.view.Window;

/**
 * The colours of SukiDroid's own pages (SukiSettingsActivity), read from the app's colour roles
 * (res/values/colors.xml, res/values-notnight/colors.xml): the same pink as the rest of the
 * settings, light or dark as the system is.
 */
final class Palette {
    final boolean light;
    final int background, card, text, secondary, accent, error, line, ripple;
    /** Cards' corners, in dp. */
    final int corner = 18;

    private Palette(Activity a) {
        light = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                != Configuration.UI_MODE_NIGHT_YES;
        background = a.getColor(R.color.bg);
        card = a.getColor(R.color.card);
        text = a.getColor(R.color.text_primary);
        secondary = a.getColor(R.color.text_secondary);
        accent = a.getColor(R.color.accent);
        error = a.getColor(R.color.error);
        line = a.getColor(R.color.line);
        ripple = a.getColor(R.color.quick_ripple);
    }

    /** The activity's colours; its theme is the manifest's, as the other settings'. */
    static Palette apply(Activity a) {
        return new Palette(a);
    }

    /** The system bars, once the activity has its window (after super.onCreate). */
    @SuppressWarnings("deprecation")
    void bars(Activity a) {
        Window w = a.getWindow();
        w.setStatusBarColor(background);
        w.setNavigationBarColor(background);
        View decor = w.getDecorView();
        int flags = decor.getSystemUiVisibility();
        int lightBars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
        decor.setSystemUiVisibility(light ? flags | lightBars : flags & ~lightBars);
    }
}
