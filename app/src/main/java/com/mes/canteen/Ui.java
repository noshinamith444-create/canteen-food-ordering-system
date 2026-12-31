package com.mes.canteen;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import android.util.Base64;

import java.util.HashMap;
import java.util.Map;

/**
 * Small design helpers so the app looks like a modern food app
 * (Zomato / Swiggy style) using only plain Android views.
 * No AndroidX, no Material library, no framework.
 */
public class Ui {

    // Brand colours (Midnight Navy + Teal-Emerald + Amber modern dining theme)
    public static final int PRIMARY = Color.parseColor("#0D9488");   // Vibrant teal-emerald
    public static final int ORANGE  = Color.parseColor("#D97706");   // Warm amber-gold
    public static final int DARK    = Color.parseColor("#0F172A");   // Midnight navy ink
    public static final int GREY    = Color.parseColor("#64748B");   // Slate grey
    public static final int LIGHT   = Color.parseColor("#F1F5F9");   // Cool ice-slate canvas
    public static final int GREEN   = Color.parseColor("#059669");   // Crisp emerald green
    public static final int WHITE   = Color.WHITE;

    // Soft background colours for food photo placeholders
    private static final int[][] PLACEHOLDERS = {
            {Color.parseColor("#CCFBF1"), Color.parseColor("#99F6E4")},
            {Color.parseColor("#FEF3C7"), Color.parseColor("#FDE68A")},
            {Color.parseColor("#E0E7FF"), Color.parseColor("#C7D2FE")},
            {Color.parseColor("#FCE7F3"), Color.parseColor("#FBCFE8")},
            {Color.parseColor("#DCFCE7"), Color.parseColor("#BBF7D0")},
    };

    public static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, (int) radiusDp));
        return g;
    }

    public static GradientDrawable roundedStroke(int color, int strokeColor, float radiusDp, Context c) {
        GradientDrawable g = rounded(color, radiusDp, c);
        g.setStroke(dp(c, 1), strokeColor);
        return g;
    }

    public static GradientDrawable headerGradient() {
        return new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{DARK, PRIMARY});
    }

    public static TextView text(Context c, String s, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** White rounded card with crisp slate border. */
    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedStroke(WHITE, Color.parseColor("#E2E8F0"), 18, c));
        card.setPadding(dp(c, 16), dp(c, 15), dp(c, 16), dp(c, 15));
        card.setElevation(dp(c, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(c, 16), dp(c, 6), dp(c, 16), dp(c, 6));
        card.setLayoutParams(lp);
        return card;
    }

    public static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    public static View spacer(Context c, int heightDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, heightDp)));
        return v;
    }

    /** Small coloured status pill, e.g. Pending / Ready / Collected. */
    public static TextView pill(Context c, String label, int bg, int fg) {
        TextView t = text(c, label, 11, fg, true);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setBackground(rounded(bg, 20, c));
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        return t;
    }

    public static int statusColor(String status) {
        if (DBHelper.STATUS_READY.equals(status)) return GREEN;
        if (DBHelper.STATUS_PENDING.equals(status)) return ORANGE;
        if (DBHelper.STATUS_COLLECTED.equals(status)) return Color.parseColor("#2563EB");
        return PRIMARY; // Cancelled / No-show
    }

    /**
     * Food image area: shows the admin-uploaded photo if there is one,
     * otherwise a colourful gradient with a big food emoji.
     */
    public static FrameLayout foodImage(Context c, DBHelper.MenuItem item, int widthDp, int heightDp) {
        FrameLayout frame = new FrameLayout(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, widthDp), dp(c, heightDp));
        frame.setLayoutParams(lp);

        int[] pair = PLACEHOLDERS[Math.abs(item.id.hashCode() % PLACEHOLDERS.length)];
        GradientDrawable grad = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, pair);
        grad.setCornerRadius(dp(c, 14));
        frame.setBackground(grad);
        frame.setClipToOutline(true);

        TextView emoji = text(c, item.emoji == null ? "🍽️" : item.emoji, 40, DARK, false);
        emoji.setGravity(Gravity.CENTER);
        frame.addView(emoji, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (item.photoBase64 != null) {
            Bitmap bmp = decodeBase64(item.photoBase64);
            if (bmp != null) {
                ImageView img = new ImageView(c);
                img.setImageBitmap(bmp);
                img.setScaleType(ImageView.ScaleType.CENTER_CROP);
                frame.addView(img, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            }
        }
        return frame;
    }

    private static final Map<String, Bitmap> PHOTO_CACHE = new HashMap<>();

    /** Decode a menu photo stored as base64 in Firestore (cached). */
    public static Bitmap decodeBase64(String base64) {
        String key = base64.length() + ":" + base64.hashCode();
        Bitmap cached = PHOTO_CACHE.get(key);
        if (cached != null) return cached;
        try {
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (bmp != null) {
                if (PHOTO_CACHE.size() > 40) PHOTO_CACHE.clear();
                PHOTO_CACHE.put(key, bmp);
            }
            return bmp;
        } catch (Exception e) {
            return null;
        }
    }

    /** Decode a photo scaled down so big camera images don't crash the app. */
    public static Bitmap decodeSampled(String path, int reqW, int reqH) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        int sample = 1;
        while (o.outWidth / sample > reqW * 2 || o.outHeight / sample > reqH * 2) sample *= 2;
        o.inJustDecodeBounds = false;
        o.inSampleSize = sample;
        return BitmapFactory.decodeFile(path, o);
    }

    public static String rupees(double v) {
        return "₹" + String.format(java.util.Locale.US, "%.0f", v);
    }
}
