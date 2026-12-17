package com.arvio.mergeproof;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.lang.reflect.Field;
import java.util.*;

/** Presentation adapter for the pinned native guide; timing and focus stay native. */
final class GraphiteGuide {
    private final float density;
    private final Set<View> styled = Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
    private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);
    private final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private Field selected, surface, elapsed, timeDot, timeLine;
    private boolean failed;
    private GraphiteGuideHeader header;

    GraphiteGuide(Activity host) {
        density = host.getResources().getDisplayMetrics().density;
        View decor = host.getWindow().getDecorView();
        decor.getViewTreeObserver().addOnPreDrawListener(() -> {
            View guide = decor.findViewWithTag("hub_graphite_guide");
            if (guide == null || !guide.isShown() || failed) {
                if (header != null) header.restorePreview();
                return true;
            }
            header = GraphiteGuideHeader.attach(host, (ViewGroup)guide);
            header.refresh();
            try {
                View grid = guide.findViewById(0x7f0b0430);
                if (grid != null) styleTree(grid);
                View ruler = guide.findViewById(0x7f0b033c);
                if (ruler != null) {
                    if (timeDot == null) {
                        timeDot = ruler.getClass().getField("ᵣːʓˆ");
                        timeLine = ruler.getClass().getField("ᵴˑʤᵷ");
                    }
                    paint(timeDot, ruler, 0xff38bdf8);
                    paint(timeLine, ruler, 0x7038bdf8);
                    styleRuler(ruler);
                }
                View details = guide.findViewById(0x7f0b031f);
                if (details != null && styled.add(details)) {
                    TextView title = details.findViewById(0x7f0b0411);
                    if (title != null) {
                        title.setTypeface(medium);
                        title.setTextSize(22);
                    }
                }
            } catch (ReflectiveOperationException error) {
                // Leave native rendering usable if a pinned mapping is changed.
                failed = true;
                android.util.Log.e("ARVIO_GRAPHITE", "Guide presentation mapping unavailable", error);
            }
            return true;
        });
    }
    private void styleTree(View view) throws ReflectiveOperationException {
        String name = view.getClass().getName();
        if (name.equals("ar.tvplayer.tv.base.ui.view.ProgramTextView")) {
            TextView text = (TextView)view;
            if (selected == null) {
                selected = view.getClass().getField("ᵵᵬᵽ");
                surface = view.getClass().getField("ᵠˏˏ");
                elapsed = view.getClass().getField("ˉᵵᵜ");
            }
            if (styled.add(view)) {
                text.setTypeface(regular);
                view.setOutlineProvider(new ViewOutlineProvider() {
                    public void getOutline(View v, Outline outline) {
                        int gap = Math.max(1, Math.round(2*density));
                        outline.setRoundRect(gap, gap, Math.max(gap, v.getWidth()-gap),
                            Math.max(gap, v.getHeight()-gap), 4*density);
                    }
                });
                view.setClipToOutline(true);
            }
            boolean focus = selected.getBoolean(view);
            boolean changed = paint(surface, view, focus ? 0xfff1f0e9 : 0xff2b2d30);
            changed |= paint(elapsed, view, focus ? 0x08161719 : 0x06ffffff);
            int color = focus ? 0xff161719 : 0xffe2e3df;
            if (text.getCurrentTextColor() != color) text.setTextColor(color);
            if (changed) view.invalidate();
            return;
        }
        if (name.equals("ar.tvplayer.tv.tvguide.ui.ChannelFrameLayout") && styled.add(view)) {
            TextView number = view.findViewById(0x7f0b0404);
            if (number != null) {
                number.setTypeface(regular);
                number.setTextColor(0xffa4a6aa);
            }
            TextView channel = view.findViewById(0x7f0b03db);
            if (channel != null) channel.setTypeface(medium);
            ImageView logo = view.findViewById(0x7f0b0224);
            if (logo != null) {
                GradientDrawable tile = new GradientDrawable();
                tile.setColor(0xff25272a); tile.setCornerRadius(5*density);
                logo.setBackground(tile);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) styleTree(group.getChildAt(i));
        }
    }
    private void styleRuler(View view) {
        if (view instanceof TextView && styled.add(view)) {
            ((TextView)view).setTypeface(regular);
            ((TextView)view).setTextColor(0xffa4a6aa);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) styleRuler(group.getChildAt(i));
        }
    }
    private static boolean paint(Field field, View view, int color) throws IllegalAccessException {
        Paint paint = (Paint)field.get(view);
        if (paint.getColor() == color) return false;
        paint.setColor(color);
        return true;
    }
}
