package com.arvio.mergeproof;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;

/** Horizontal shortcuts invoke native group rows; the native full group list remains available. */
final class GraphiteGuideHeader {
    private static final Map<Activity, WeakReference<GraphiteGuideHeader>> ACTIVE = new WeakHashMap<>();
    private final Activity host;
    private final ViewGroup guide;
    private final FrameLayout overlay;
    private final LinearLayout tabs;
    private final HorizontalScrollView scroll;
    private final TextView heading, footer;
    private final TextClock clock;
    private final float density;
    private String signature = "", chosen = "All channels";
    private View preview;
    private boolean previewScaled;
    private int consumedRelease = -1;
    private Method selectedPosition, layoutManager, viewAtPosition;
    private boolean selectionMappingFailed;
    private final Set<View> styledHints = Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
    private static final String GUIDE_HINTS =
        "OK  Watch     Hold OK  Options     ↑  Filters     Hold ←  Past guide     Back  Menu";
    private static final String FILTER_HINTS =
        "← / →  Browse filters     OK  Apply     ↓  Guide     Back  Guide";

    static GraphiteGuideHeader attach(Activity host, ViewGroup guide) {
        WeakReference<GraphiteGuideHeader> reference = ACTIVE.get(host);
        GraphiteGuideHeader old = reference == null ? null : reference.get();
        if (old != null && old.guide == guide) return old;
        if (old != null) old.restorePreview();
        GraphiteGuideHeader result = new GraphiteGuideHeader(host, guide);
        ACTIVE.put(host, new WeakReference<>(result));
        return result;
    }
    private GraphiteGuideHeader(Activity host, ViewGroup guide) {
        this.host = host; this.guide = guide;
        density = host.getResources().getDisplayMetrics().density;
        overlay = new FrameLayout(host);
        overlay.setTag("HUB_GUIDE_HEADER");
        overlay.setClipChildren(true);
        overlay.setClipToPadding(true);
        guide.addView(overlay, new ViewGroup.LayoutParams(-1, -1));
        heading = text("EXTREME HUB  /  LIVE TV", 11, 0xfff3f2ef);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heading.setLetterSpacing(.12f);
        overlay.addView(heading);
        clock = new TextClock(host);
        clock.setTextSize(11);
        clock.setTextColor(0xffa4a6aa);
        clock.setFormat12Hour("EEE d MMM · h:mm a");
        clock.setFormat24Hour("EEE d MMM · HH:mm");
        clock.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        clock.setSingleLine(true);
        clock.setEllipsize(android.text.TextUtils.TruncateAt.END);
        overlay.addView(clock);
        scroll = new HorizontalScrollView(host);
        scroll.setTag("HUB_GUIDE_FILTER_VIEWPORT");
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipChildren(true);
        scroll.setClipToPadding(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        tabs = new LinearLayout(host);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(tabs, new ViewGroup.LayoutParams(-2, -1));
        overlay.addView(scroll);
        // The native groups panel may not be bound on first entry. Never leave
        // the entire shortcut row empty while waiting for its category rows.
        addTab("All groups ›", this::openGroups);
        footer = text(GUIDE_HINTS, 10, 0xffa4a6aa);
        footer.setBackgroundColor(0xff151617);
        footer.setPadding(dp(16), 0, dp(16), 0);
        overlay.addView(footer);
    }
    private int dp(float n) { return Math.round(n*density); }
    private TextView text(String value, int size, int color) {
        TextView view = new TextView(host);
        view.setText(value); view.setTextSize(size); view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setSingleLine(true);
        return view;
    }
    private void place(View view, int x, int y, int width, int height) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams)view.getLayoutParams();
        if (p == null || p.width != width || p.height != height || p.leftMargin != x || p.topMargin != y) {
            p = new FrameLayout.LayoutParams(width, height);
            p.leftMargin = x; p.topMargin = y;
            view.setLayoutParams(p);
        }
    }
    void refresh() {
        if (!guide.isShown()) { restorePreview(); return; }
        int width = guide.getWidth(), height = guide.getHeight();
        if (width == 0 || height == 0) return;
        // The native menu slides a full-width guide partly outside its parent.
        // Size our chrome to the visible intersection, not that offscreen width.
        android.graphics.Rect visible = new android.graphics.Rect();
        android.graphics.Point origin = new android.graphics.Point();
        if (!guide.getGlobalVisibleRect(visible, origin)) return;
        int left = Math.max(0, visible.left-origin.x);
        int right = Math.min(width, visible.right-origin.x);
        int available = Math.max(0, right-left);
        int inset = Math.min(dp(16), available/2);
        overlay.setClipBounds(new android.graphics.Rect(left, 0, right, height));
        View ruler = guide.findViewById(0x7f0b03a6);
        int rulerY = ruler == null ? dp(204) : ruler.getTop();
        boolean compact = available < dp(640);
        String brand = compact ? "EXTREME HUB" : "EXTREME HUB  /  LIVE TV";
        if (!brand.contentEquals(heading.getText())) heading.setText(brand);
        String clock12 = compact ? "h:mm a" : "EEE d MMM · h:mm a";
        String clock24 = compact ? "HH:mm" : "EEE d MMM · HH:mm";
        if (!clock12.contentEquals(clock.getFormat12Hour())) {
            clock.setFormat12Hour(clock12);
            clock.setFormat24Hour(clock24);
        }
        int clockWidth = Math.min(available/2, dp(compact ? 90 : 220));
        int headingWidth = Math.max(0, available-2*inset-clockWidth-dp(12));
        place(heading, left+inset, 0, headingWidth, dp(28));
        place(clock, right-inset-clockWidth, 0, clockWidth, dp(28));
        place(scroll, left+inset, Math.max(dp(140), rulerY-dp(39)),
            Math.max(0, available-2*inset), dp(34));
        place(footer, left, height-dp(26), available, dp(26));
        TextView nativeHint = guide.findViewById(0x7f0b03ec);
        if (nativeHint != null && styledHints.add(nativeHint)) {
            GradientDrawable background = fill(0xf2222427);
            background.setStroke(dp(1), 0xff42464b);
            nativeHint.setBackground(background);
            nativeHint.setTextColor(0xffd3d5d7);
            nativeHint.setTextSize(12);
            nativeHint.setPadding(dp(12), dp(9), dp(12), dp(9));
            nativeHint.setTranslationY(-dp(26));
        }
        View grid = guide.findViewById(0x7f0b0430);
        if (grid != null && grid.getPaddingBottom() != dp(30))
            grid.setPadding(grid.getPaddingLeft(), grid.getPaddingTop(), grid.getPaddingRight(), dp(30));
        View details = guide.findViewById(0x7f0b031f);
        if (details != null) {
            if (details.getTranslationY() != dp(20)) details.setTranslationY(dp(20));
            TextView description = details.findViewById(0x7f0b040d);
            if (description != null && description.getMaxLines() != 3) description.setMaxLines(3);
            // Reserve the lower part of the original details area for the tabs.
            details.setClipBounds(new android.graphics.Rect(0, 0, details.getWidth(),
                Math.max(0, rulerY-dp(44)-details.getTop()-dp(20))));
        }
        preview = host.findViewById(0x7f0b00eb);
        if (preview != null && preview.getWidth() < width*.75f && preview.getHeight() < height*.6f) {
            preview.setPivotX(0); preview.setPivotY(0);
            if (preview.getScaleX() != .72f) { preview.setScaleX(.72f); preview.setScaleY(.72f); }
            if (preview.getTranslationY() != dp(20)) preview.setTranslationY(dp(20));
            previewScaled = true;
        } else restorePreview();
        refreshTabs();
        containWholeTabs();
        String hints = tabs.hasFocus() ? FILTER_HINTS : GUIDE_HINTS;
        if (!hints.contentEquals(footer.getText())) footer.setText(hints);
    }
    private void containWholeTabs() {
        int width = scroll.getWidth();
        if (width <= 0) return;
        int maximumScroll = Math.max(0, tabs.getWidth()-width);
        if (scroll.getScrollX() > maximumScroll)
            scroll.scrollTo(maximumScroll, 0);
        int left = scroll.getScrollX(), right = left + width;
        int first = -1, last = -1;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View tab = tabs.getChildAt(i);
            if (tab.getWidth() > 0 && tab.getLeft() >= left && tab.getRight() <= right) {
                if (first < 0) first = tab.getLeft();
                last = tab.getRight();
            }
        }
        // A phone resize or a recycled list can strand the viewport between
        // two long tabs. Snap to a whole tab instead of hiding the entire row.
        if (first < 0 && tabs.getChildCount() > 0 && !tabs.isLayoutRequested()) {
            View anchor = tabs.getChildAt(0);
            for (int i = 0; i < tabs.getChildCount(); i++) {
                View candidate = tabs.getChildAt(i);
                if (candidate.hasFocus() || candidate.getRight() > left) {
                    anchor = candidate;
                    break;
                }
            }
            scroll.scrollTo(Math.min(maximumScroll, anchor.getLeft()), 0);
            left = scroll.getScrollX();
            right = left+width;
            for (int i = 0; i < tabs.getChildCount(); i++) {
                View tab = tabs.getChildAt(i);
                if (tab.getWidth() > 0 && tab.getLeft() >= left && tab.getRight() <= right) {
                    if (first < 0) first = tab.getLeft();
                    last = tab.getRight();
                }
            }
        }
        // Centre the complete visible run, rather than leaving the space of a
        // hidden edge fragment on just one side. Layout positions stay intact
        // for native focus scrolling; drawing and touch bounds move together.
        float offset = first < 0 ? 0 : (left + (width - (last-first))/2f) - first;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView tab = (TextView)tabs.getChildAt(i);
            int maximum = Math.max(dp(40), width-dp(32));
            if (tab.getMaxWidth() != maximum) tab.setMaxWidth(maximum);
            // Keep offscreen tabs focusable so remote navigation can bring them
            // into view, but never draw a fragment of a label at either edge.
            boolean complete = tab.getWidth() > 0 && tab.getLeft() >= left &&
                tab.getRight() <= right;
            float alpha = complete ? 1f : 0f;
            if (tab.getAlpha() != alpha) tab.setAlpha(alpha);
            if (tab.getTranslationX() != offset) tab.setTranslationX(offset);
            tab.setImportantForAccessibility(complete ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO :
                View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
    }
    void restorePreview() {
        if (previewScaled && preview != null) {
            preview.setScaleX(1); preview.setScaleY(1); preview.setTranslationY(0);
            previewScaled = false;
        }
    }
    private void refreshTabs() {
        ViewGroup groups = findGroups(host.getWindow().getDecorView());
        if (groups == null) return;
        syncNativeSelection(groups);
        List<View> rows = new ArrayList<>();
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < groups.getChildCount(); i++) {
            View row = groups.getChildAt(i);
            TextView label = row.findViewById(0x7f0b03ea);
            if (label == null || label.getText().length() == 0) continue;
            rows.add(row); key.append(label.getText()).append('\n');
        }
        if (rows.isEmpty()) return;
        if (key.toString().equals(signature)) {
            updateSelectedTabs();
            return;
        }
        // Recycled native rows are resolved again by text on activation.
        signature = key.toString();
        View focus = tabs.findFocus();
        String focusedName = focus instanceof TextView ? ((TextView)focus).getText().toString() : null;
        tabs.removeAllViews();
        for (View row : rows) {
            String name = ((TextView)row.findViewById(0x7f0b03ea)).getText().toString();
            addTab(name, () -> activate(name));
        }
        addTab("All groups ›", this::openGroups);
        if (focusedName != null) {
            for (int i = 0; i < tabs.getChildCount(); i++) {
                TextView tab = (TextView)tabs.getChildAt(i);
                if (focusedName.contentEquals(tab.getText())) { tab.requestFocus(); return; }
            }
            focusChosenTab();
        }
    }
    // There can be several inflated native grids with the same ID. Prefer a
    // populated visible one over the first (possibly empty) hidden instance.
    private ViewGroup findGroups(View root) {
        ViewGroup best = null;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)root;
            if (root.getId() == 0x7f0b0435 || isCategoryGrid(group)) best = group;
            for (int i = 0; i < group.getChildCount(); i++) {
                ViewGroup candidate = findGroups(group.getChildAt(i));
                if (candidate != null && (best == null ||
                        groupScore(candidate) > groupScore(best))) best = candidate;
            }
        }
        return best;
    }
    private boolean isCategoryGrid(ViewGroup group) {
        if (!group.getClass().getName().endsWith("VerticalGridView")) return false;
        // Identify native category rows themselves, rather than assuming the
        // same container ID across all of the player's guide configurations.
        for (int i = 0; i < group.getChildCount(); i++)
            if (group.getChildAt(i).findViewById(0x7f0b03ea) instanceof TextView) return true;
        return false;
    }
    private int groupScore(ViewGroup group) {
        boolean populated = group.findViewById(0x7f0b03ea) != null;
        return (populated ? 4 : 0) + (group.isShown() ? 2 : 0) + (group.hasFocus() ? 1 : 0);
    }
    private void syncNativeSelection(ViewGroup groups) {
        if (selectionMappingFailed) return;
        try {
            if (selectedPosition == null) {
                selectedPosition = groups.getClass().getMethod("getSelectedPosition");
                layoutManager = groups.getClass().getMethod("getLayoutManager");
                // Pinned RecyclerView.LayoutManager.findViewByPosition.
                viewAtPosition = host.getClassLoader().loadClass("ʿᵖʞ").getMethod("ˉᵲ", int.class);
            }
            int position = (Integer)selectedPosition.invoke(groups);
            Object manager = layoutManager.invoke(groups);
            View row = manager == null ? null : (View)viewAtPosition.invoke(manager, position);
            TextView label = row == null ? null : row.findViewById(0x7f0b03ea);
            if (label != null && label.getText().length() > 0) chosen = label.getText().toString();
        } catch (ReflectiveOperationException error) {
            selectionMappingFailed = true;
            android.util.Log.e("ARVIO_GRAPHITE", "Native category selection mapping unavailable", error);
        }
    }
    private void updateSelectedTabs() {
        for (int i = 0; i < tabs.getChildCount(); i++) {
            TextView tab = (TextView)tabs.getChildAt(i);
            boolean selected = chosen.contentEquals(tab.getText());
            if (tab.isSelected() != selected) tab.setSelected(selected);
        }
    }
    private void focusChosenTab() {
        for (int i = 0; i < tabs.getChildCount(); i++)
            if (tabs.getChildAt(i).isSelected()) { tabs.getChildAt(i).requestFocus(); return; }
        if (tabs.getChildCount() > 0) tabs.getChildAt(0).requestFocus();
    }
    private void addTab(String name, Runnable action) {
        TextView tab = text(name, 13, 0xfff3f2ef);
        tab.setTag("HUB_GUIDE_TAB");
        tab.setId(View.generateViewId());
        tab.setPadding(dp(13), 0, dp(13), 0);
        tab.setFocusable(true);
        tab.setFocusableInTouchMode(true);
        tab.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tab.setOnTouchListener((view, event) -> view.getAlpha() == 0f);
        tab.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused},{}},
            new int[]{0xff161719,0xffe2e3df}));
        android.graphics.drawable.StateListDrawable background = new android.graphics.drawable.StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused}, fill(0xfff1f0e9));
        background.addState(new int[]{android.R.attr.state_selected}, fill(0xff34373a));
        background.addState(new int[]{}, fill(Color.TRANSPARENT));
        tab.setBackground(background);
        tab.setSelected(name.equals(chosen));
        tab.setOnClickListener(v -> action.run());
        tab.setOnFocusChangeListener((v, focused) -> {
            if (focused) scroll.smoothScrollTo(Math.max(0, v.getLeft()-dp(16)), 0);
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(30));
        p.rightMargin = dp(7);
        tabs.addView(tab, p);
    }
    private GradientDrawable fill(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color); shape.setCornerRadius(dp(5));
        return shape;
    }
    private void activate(String name) {
        ViewGroup groups = findGroups(host.getWindow().getDecorView());
        if (groups == null) return;
        for (int i = 0; i < groups.getChildCount(); i++) {
            View row = groups.getChildAt(i);
            TextView label = row.findViewById(0x7f0b03ea);
            if (label != null && name.contentEquals(label.getText())) {
                row.requestFocus();
                row.performClick();
                chosen = name;
                updateSelectedTabs();
                guide.post(() -> focusGrid());
                return;
            }
        }
        openGroups();
    }
    private void focusGrid() {
        View grid = guide.findViewById(0x7f0b0430);
        if (grid != null) grid.requestFocus();
    }
    private void openGroups() {
        focusGrid();
        host.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT));
        host.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT));
    }
    static boolean dispatch(Activity host, KeyEvent event) {
        WeakReference<GraphiteGuideHeader> reference = ACTIVE.get(host);
        GraphiteGuideHeader ui = reference == null ? null : reference.get();
        if (ui == null || !ui.guide.isShown()) return false;
        View focus = host.getCurrentFocus();
        int key = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (!down && ui.consumedRelease == key) {
            ui.consumedRelease = -1;
            return true;
        }
        if (focus != null && "HUB_GUIDE_TAB".equals(focus.getTag())) {
            if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (down) {
                    int index = ui.tabs.indexOfChild(focus) + (key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                    if (index >= 0 && index < ui.tabs.getChildCount()) ui.tabs.getChildAt(index).requestFocus();
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_DOWN || key == KeyEvent.KEYCODE_BACK) {
                if (down) { ui.consumedRelease = key; ui.focusGrid(); }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
                if (!down && !event.isCanceled()) focus.performClick();
                return true;
            }
        }
        View grid = ui.guide.findViewById(0x7f0b0430);
        if (key == KeyEvent.KEYCODE_DPAD_UP && grid != null && grid.hasFocus() &&
                !grid.canScrollVertically(-1) && ui.tabs.getChildCount() > 0 &&
                grid instanceof ViewGroup && ((ViewGroup)grid).getChildCount() > 0 &&
                ((ViewGroup)grid).getChildAt(0).hasFocus()) {
            if (down) ui.focusChosenTab();
            return true;
        }
        return false;
    }
}
