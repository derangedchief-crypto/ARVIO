package com.arvio.mergeproof;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Presentation only: native views retain their binding IDs and input handlers. */
public final class GraphiteChrome {
    private static final int PAPER = 0xfff1f0e9, INK = 0xff161719, BLUE = 0xff38bdf8;
    private static final int[] ROWS = {0x7f0b07fe, 0x7f0b0213, 0x7f0b0216,
        0x7f0b0210, 0x7f0b0214, 0x7f0b0212, 0x7f0b0211, 0x7f0b0459, 0x7f0b0215};
    private static final String[] LABELS = {"Home", "Search", "Live TV", "Movies",
        "Series", "Recordings", "My list", null, "Settings"};
    private static final Map<View, Boolean> INSTALLED = new WeakHashMap<>();
    private static final ColorStateList INK_STATES = new ColorStateList(
        new int[][]{{android.R.attr.state_focused}, {android.R.attr.state_pressed}, {}},
        new int[]{INK, INK, PAPER});

    public static void install(Activity host) {
        View decor = host.getWindow().getDecorView();
        if (INSTALLED.put(decor, true) != null) return;
        new GraphiteGuide(host);
        Set<View> styled = Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
        Runnable apply = () -> {
            for (int i = 0; i < ROWS.length; i++) {
                View row = host.findViewById(ROWS[i]);
                if (row == null || !styled.add(row)) continue;
                TextView label = row.findViewById(0x7f0b0422);
                ImageView icon = row.findViewById(0x7f0b021f);
                if (label == null || icon == null) continue;
                row.setBackground(new NavigationSurface(host));
                label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                label.setLetterSpacing(.035f);
                label.setTextSize(15);
                label.setTextColor(INK_STATES);
                if (LABELS[i] != null) label.setText(LABELS[i]);
                if (i != 7) icon.setImageDrawable(new LineIcon(host, i));
                icon.setImageTintList(INK_STATES);
            }
            // Locate by the loader's public asset tag suffix instead of changing
            // any of the original bound logo views.
            ViewGroup group = host.findViewById(0x7f0b026a);
            if (group != null) for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof ImageView && child.getTag() instanceof String &&
                        child.getTag().toString().endsWith("_LOGO") && styled.add(child)) {
                    ((ImageView) child).setImageDrawable(new Wordmark(host));
                    ViewGroup.LayoutParams p = child.getLayoutParams();
                    p.width = dp(host, 150); p.height = dp(host, 42);
                    child.setLayoutParams(p);
                } else if (child instanceof ImageView && child.getTag() instanceof String &&
                        child.getTag().toString().endsWith("_ICON") && styled.add(child)) {
                    ((ImageView) child).setImageDrawable(new LineIcon(host, 9));
                    ((ImageView) child).setImageTintList(ColorStateList.valueOf(BLUE));
                }
            }
            for (String tag : new String[]{"hub_graphite_banner", "hub_graphite_controls"}) {
                View panel = decor.findViewWithTag(tag);
                if (panel == null) continue;
                stylePlayerButtons(host, panel, styled);
                if (!styled.add(panel)) continue;
                boolean banner = tag.endsWith("banner");
                if (!banner) panel = panel.findViewById(0x7f0b0204);
                if (panel != null) {
                    panel.setBackground(new PlayerSurface(host, true));
                    panel.setPadding(dp(host, 12), dp(host, 34), dp(host, 12), dp(host, 16));
                    TextView title = panel.findViewById(0x7f0b0411);
                    if (title != null) {
                        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                        title.setTextSize(22);
                        title.setTextColor(PAPER);
                    }
                    for (int id : new int[]{0x7f0b040f, 0x7f0b0410, 0x7f0b040d,
                            0x7f0b03f8, 0x7f0b03f9}) {
                        TextView detail = panel.findViewById(id);
                        if (detail == null) continue;
                        detail.setTextColor(0xffb6b9bd);
                        detail.setTextSize(id == 0x7f0b03f9 ? 15 : 14);
                    }
                    for (int id : new int[]{0x7f0b0425, 0x7f0b03e9, 0x7f0b03d6}) {
                        TextView badge = panel.findViewById(id);
                        if (badge == null) continue;
                        badge.setBackground(playerTile(host, 0xff34383d));
                        badge.setTextColor(0xffd9e0e5);
                        badge.setTextSize(10);
                        badge.setPadding(dp(host, 5), dp(host, 2), dp(host, 5), dp(host, 2));
                    }
                    View logo = panel.findViewById(0x7f0b0224);
                    if (logo != null) {
                        logo.setBackground(playerTile(host, 0xff292d31));
                        logo.setClipToOutline(true);
                    }
                    ProgressBar progress = panel.findViewById(0x7f0b0304);
                    if (progress != null) progress.setProgressTintList(ColorStateList.valueOf(BLUE));
                }
            }
        };
        decor.getViewTreeObserver().addOnGlobalLayoutListener(apply::run);
        apply.run();
    }

    private static GradientDrawable playerTile(Activity host, int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(host, 6));
        return shape;
    }

    private static void stylePlayerButtons(Activity host, View view, Set<View> styled) {
        if (view.getClass().getSimpleName().equals("CircleButton") && styled.add(view)) {
            ImageView icon = view.findViewById(0x7f0b021f);
            if (icon != null) {
                icon.setImageTintList(INK_STATES);
                StateListDrawable surface = new StateListDrawable();
                surface.addState(new int[]{android.R.attr.state_focused}, playerTile(host, PAPER));
                surface.addState(new int[]{android.R.attr.state_pressed}, playerTile(host, PAPER));
                surface.addState(new int[]{}, playerTile(host, 0xe6292d31));
                icon.setBackground(surface);
            }
            TextView label = view.findViewById(0x7f0b03ef);
            if (label != null) {
                label.setTextColor(PAPER);
                label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++)
                stylePlayerButtons(host, group.getChildAt(i), styled);
        }
    }

    private static int dp(Activity host, int n) {
        return Math.round(n * host.getResources().getDisplayMetrics().density);
    }
    private abstract static class Drawing extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final float density;
        Drawing(Activity host) { density = host.getResources().getDisplayMetrics().density; }
        public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
    private static final class NavigationSurface extends Drawing {
        NavigationSurface(Activity host) { super(host); }
        public boolean isStateful() { return true; }
        protected boolean onStateChange(int[] state) { invalidateSelf(); return true; }
        public void draw(Canvas canvas) {
            boolean focus = false, selected = false;
            for (int s : getState()) {
                focus |= s == android.R.attr.state_focused || s == android.R.attr.state_pressed;
                selected |= s == android.R.attr.state_selected || s == android.R.attr.state_activated;
            }
            Rect b = getBounds();
            paint.setColor(focus ? PAPER : selected ? 0xff303338 : Color.TRANSPARENT);
            canvas.drawRoundRect(b.left + 4*density, b.top + 2*density,
                b.right - 4*density, b.bottom - 2*density, 6*density, 6*density, paint);
            if (selected && !focus) {
                paint.setColor(BLUE);
                canvas.drawRoundRect(b.left + 4*density, b.top + 10*density,
                    b.left + 6*density, b.bottom - 10*density, density, density, paint);
            }
        }
    }
    private static final class Wordmark extends Drawing {
        Wordmark(Activity host) { super(host); }
        public int getIntrinsicWidth() { return (int)(150*density); }
        public int getIntrinsicHeight() { return (int)(42*density); }
        public void draw(Canvas canvas) {
            canvas.save();
            canvas.translate(getBounds().left, getBounds().top);
            canvas.scale(getBounds().width()/150f, getBounds().height()/42f);
            paint.setColor(BLUE); paint.setStrokeWidth(3); paint.setStrokeCap(Paint.Cap.SQUARE);
            canvas.drawLine(3, 10, 23, 31, paint); canvas.drawLine(23, 10, 3, 31, paint);
            paint.setColor(PAPER); paint.setTypeface(Typeface.create("sans-serif-medium", 0));
            paint.setTextSize(13); canvas.drawText("EXTREME", 35, 19, paint);
            paint.setColor(0xffa4a6aa); paint.setTextSize(9);
            canvas.drawText("H U B   /   T V", 35, 33, paint);
            canvas.restore();
        }
    }
    private static final class PlayerSurface extends Drawing {
        final boolean banner;
        PlayerSurface(Activity host, boolean banner) { super(host); this.banner = banner; }
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            paint.setColor(banner ? 0xf2202224 : 0xe6151617);
            canvas.drawRoundRect(new RectF(b), 10*density, 10*density, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(density);
            paint.setColor(0xff3a3e43);
            canvas.drawRoundRect(b.left+density/2, b.top+density/2,
                b.right-density/2, b.bottom-density/2, 10*density, 10*density, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(BLUE);
            canvas.drawRect(b.left + 16*density, b.top, b.left + 64*density, b.top + 2*density, paint);
            if (banner) {
                paint.setTypeface(Typeface.create("sans-serif-medium", 0));
                paint.setTextSize(10*density); paint.setColor(PAPER);
                canvas.drawText("EXTREME HUB  /  LIVE TV", b.left + 16*density, b.top + 21*density, paint);
            }
        }
    }
    /** Consistent 24dp outline set; no font-dependent icon glyphs. */
    private static final class LineIcon extends Drawing {
        final int kind;
        private ColorStateList tint = ColorStateList.valueOf(PAPER);
        LineIcon(Activity host, int kind) { super(host); this.kind = kind; }
        public void setTintList(ColorStateList tint) {
            this.tint = tint == null ? ColorStateList.valueOf(PAPER) : tint;
            invalidateSelf();
        }
        public boolean isStateful() { return true; }
        protected boolean onStateChange(int[] state) { invalidateSelf(); return true; }
        public int getIntrinsicWidth() { return (int)(24*density); }
        public int getIntrinsicHeight() { return (int)(24*density); }
        public void draw(Canvas c) {
            c.save(); c.translate(getBounds().left, getBounds().top);
            c.scale(getBounds().width()/24f, getBounds().height()/24f);
            paint.setColor(tint.getColorForState(getState(), tint.getDefaultColor()));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f); paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            Path p = new Path();
            switch (kind) {
                case 0:
                    p.moveTo(3, 11); p.lineTo(12, 3); p.lineTo(21, 11);
                    p.moveTo(5, 10); p.lineTo(5, 21); p.lineTo(10, 21);
                    p.lineTo(10, 15); p.lineTo(14, 15); p.lineTo(14, 21);
                    p.lineTo(19, 21); p.lineTo(19, 10); c.drawPath(p, paint); break;
                case 1:
                    c.drawCircle(10, 10, 6, paint); c.drawLine(15, 15, 21, 21, paint); break;
                case 2:
                    c.drawRoundRect(3, 5, 21, 18, 2, 2, paint);
                    c.drawLine(8, 22, 16, 22, paint); c.drawLine(12, 18, 12, 22, paint); break;
                case 3:
                    c.drawRoundRect(3, 4, 21, 21, 2, 2, paint);
                    c.drawLine(3, 9, 21, 9, paint);
                    for (int x = 7; x < 21; x += 6) c.drawLine(x, 4, x-3, 9, paint);
                    break;
                case 4:
                    c.drawRoundRect(3, 8, 21, 21, 2, 2, paint);
                    c.drawLine(6, 4, 18, 4, paint); break;
                case 5:
                    c.drawCircle(12, 12, 9, paint); c.drawCircle(12, 12, 3, paint); break;
                case 6:
                    p.moveTo(6, 3); p.lineTo(18, 3); p.lineTo(18, 21);
                    p.lineTo(12, 17); p.lineTo(6, 21); p.close(); c.drawPath(p, paint); break;
                case 9:
                    c.drawLine(4, 4, 20, 20, paint); c.drawLine(20, 4, 4, 20, paint); break;
                default:
                    c.drawCircle(12, 12, 6, paint); c.drawCircle(12, 12, 2, paint);
                    for (int a = 0; a < 360; a += 60) {
                        c.save(); c.rotate(a, 12, 12); c.drawLine(12, 3, 12, 6, paint); c.restore();
                    }
            }
            paint.setStyle(Paint.Style.FILL); c.restore();
        }
    }
}
