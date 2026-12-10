// SPDX-License-Identifier: Apache-2.0
package org.missing_foss.commutebar;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import me.jxl.kiosk.plugins.KsTheme;
import me.jxl.kiosk.plugins.OverlayFactory;

/**
 * Draws a {@link Frame}: the expanded bar, one row per line, or the tab. The
 * rows are kept and their text changed in place, as the SDK advises for
 * low-power panels. Everything here runs on the main thread; the plugin hands
 * frames over with {@link #show}.
 */
final class BarView implements OverlayFactory {
    /** A row's children, in order. */
    private static final int ICON = 0, NAME = 1, TIME = 2, DELAY = 3, IN = 4, HINT = 5, PLATFORM = 6, GAP = 7, ARRIVAL = 8, THEN = 9;

    private final CommuteBarPlugin plugin;
    private volatile Frame frame = Frame.HIDDEN;
    /** The current view and theme; KS may build a new view at any time. Main thread only. */
    private LinearLayout root;
    /** The credit line, kept after the rows while the frame has credits. */
    private TextView credit;
    private KsTheme theme;

    BarView(CommuteBarPlugin plugin) { this.plugin = plugin; }

    void show(Frame frame) {
        this.frame = frame;
        LinearLayout r = root;
        if (r != null) r.post(() -> { if (root == r) render(); });
    }

    @Override public View create(Context context, KsTheme theme) {
        LinearLayout r = new LinearLayout(context);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        root = r;
        this.theme = theme;
        render();
        return r;
    }

    @Override public void onThemeChanged(View view, KsTheme theme) {
        this.theme = theme;
        if (view == root) render();
    }

    @Override public void onDestroy(View view) {
        if (view == root) root = null;
    }

    private void render() {
        Frame f = frame;
        LinearLayout r = root;
        if (r == null || theme == null) return;
        boolean tab = f.mode == Frame.Mode.COLLAPSED;
        GradientDrawable background = new GradientDrawable();
        background.setColor(theme.color("surfaceContainerHigh"));
        if (tab) {
            background.setCornerRadius(theme.px(TAB_RADIUS));
            background.setStroke(theme.px(1), theme.color("outlineVariant"));
        }
        r.setBackground(background);
        int pad = tab ? 0 : theme.px(Frame.LIST_PAD_DP);
        r.setPadding(0, pad, 0, pad);
        // The credit's box, if any, is the last child, after the rows.
        if (credit != null && credit.getParent() != null && ((View) credit.getParent()).getParent() == r) r.removeView((View) credit.getParent());
        while (r.getChildCount() > f.lines.size()) r.removeViewAt(r.getChildCount() - 1);
        while (r.getChildCount() < f.lines.size()) r.addView(row(r.getContext()), new LinearLayout.LayoutParams(
            tab ? LinearLayout.LayoutParams.WRAP_CONTENT : LinearLayout.LayoutParams.MATCH_PARENT, theme.px(tab ? CommuteBarPlugin.TAB_DP : Frame.LINE_DP)));
        // The screen's width in dp: a narrow kiosk drops "then", then the arrival, then the platform, rather than cut them off.
        android.util.DisplayMetrics metrics = r.getResources().getDisplayMetrics();
        int width = Math.round(metrics.widthPixels / metrics.density);
        for (int i = 0; i < f.lines.size(); i++) fill((LinearLayout) r.getChildAt(i), f.lines.get(i), tab, width);
        if (!f.credits.isEmpty()) r.addView(credit(r.getContext(), f.credits), new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, theme.px(Frame.CREDIT_DP)));
    }

    /** "Data from Entur", in the bar's smallest text, at the end of a line, under a divider inset as the rows are. */
    private View credit(Context context, java.util.List<String> names) {
        if (credit == null || credit.getContext() != context) {
            credit = new TextView(context);
            credit.setSingleLine(true);
            credit.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        }
        if (credit.getParent() instanceof ViewGroup) ((ViewGroup) credit.getParent()).removeView(credit);
        credit.setText(Words.fill(Words.now().credit, TextUtils.join(", ", names)));
        theme.styleText(credit, 12, 400, "onSurfaceVariant");
        credit.setPadding(theme.px(16), 0, theme.px(16), 0);
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        View divider = new View(context);
        divider.setBackgroundColor(theme.color("outlineVariant"));
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, theme.px(1));
        line.setMarginStart(theme.px(16));
        line.setMarginEnd(theme.px(16));
        box.addView(divider, line);
        box.addView(credit, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        return box;
    }

    private static final int TAB_RADIUS = 16;

    private LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(new ImageView(context), new LinearLayout.LayoutParams(theme.px(20), theme.px(20)));
        for (int i = NAME; i <= THEN; i++) {
            TextView text = new TextView(context);
            text.setSingleLine(true);
            text.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(text, i == GAP
                ? new LinearLayout.LayoutParams(0, 1, 1f)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        return row;
    }

    private void fill(LinearLayout row, Line line, boolean tab, int widthDp) {
        Words words = Words.now();
        String ink = line.stale ? "onSurfaceVariant" : "onSurface";
        row.setPadding(theme.px(tab ? 12 : 16), 0, theme.px(16), 0);
        row.setAlpha(line.stale ? 0.6f : 1f);
        ImageView icon = (ImageView) row.getChildAt(ICON);
        icon.setImageDrawable(icon(line.commute.icon, ink));
        set(row, NAME, line.commute.name, 16, 500, ink, tab ? 8 : 12, tab ? 0 : 80);
        set(row, TIME, line.time, 16, 600, ink, 12, 0);
        set(row, DELAY, line.delay, 16, 600, "error", 6, 0);
        set(row, IN, tab ? "" : line.in, 16, 400, ink, 12, 0);
        String role = line.stale ? "onSurfaceVariant" : line.hintTone == Line.Tone.ALERT ? "error"
            : line.hintTone == Line.Tone.PRIMARY ? "primary" : line.hintTone == Line.Tone.MUTED ? "onSurfaceVariant" : ink;
        set(row, HINT, line.hint, 16, line.hintTone == Line.Tone.ALERT || line.hintTone == Line.Tone.PRIMARY ? 600 : 400, role, 12, 0);
        set(row, PLATFORM, tab || !Frame.platformFits(widthDp, words) ? "" : line.platform, 14, 400, "onSurfaceVariant", 12, 0);
        row.getChildAt(GAP).setVisibility(tab ? View.GONE : View.VISIBLE);
        boolean arrival = !tab && !line.arrival.isEmpty() && Frame.arrivalFits(widthDp, words);
        set(row, ARRIVAL, arrival ? line.arrival : "", 14, 400, "onSurfaceVariant", 12, 0);
        set(row, THEN, tab || !Frame.thenFits(widthDp, arrival, words) ? "" : line.then, 14, 400, "onSurfaceVariant", 12, 0);
        row.setOnClickListener(v -> {
            // Outside KS's guards: a session that ended between the tap and the call must not end the app.
            try {
                if (tab) plugin.tabTapped(); else plugin.tapped(line.commute);
            } catch (RuntimeException sessionEnded) {}
        });
    }

    private void set(LinearLayout row, int index, String text, float sp, int weight, String role, int marginDp, int minWidthDp) {
        TextView view = (TextView) row.getChildAt(index);
        view.setText(text);
        view.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        theme.styleText(view, sp, weight, role);
        view.setMinWidth(theme.px(minWidthDp));
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) view.getLayoutParams();
        params.setMarginStart(theme.px(marginDp));
        view.setLayoutParams(params);
    }

    /** A KS icon, or none on Kiosk Satellite versions without KsTheme.icon or for a name it doesn't know. */
    private Drawable icon(String name, String role) {
        try {
            return theme.icon(name, role);
        } catch (LinkageError | RuntimeException none) {
            return null;
        }
    }
}
