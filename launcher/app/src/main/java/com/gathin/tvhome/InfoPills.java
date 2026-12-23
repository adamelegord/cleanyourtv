package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.style.ReplacementSpan;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Personal fork: prayer-times pill (top right, under the top buttons) and weather pill
 *  (top, right of the greeting) for Pondok Kelapa, Jakarta. Data: Aladhan (Kemenag
 *  method 20, Shafi'i Asr) and Open-Meteo, fetched off the main thread, refreshed
 *  with the minute tick at most every 30 minutes. Failures keep the last text. */
final class InfoPills {
    private static final double LAT = -6.2350, LON = 106.9150;
    private final TextView prayer, weather;
    private final Handler main = new Handler(Looper.getMainLooper());
    private long lastFetch = 0;
    private String[] names = {"Fajr", "Dhuhr", "Asr", "Maghrib", "Isha"};
    private String[] times = null;

    InfoPills(Activity activity) {
        float d = activity.getResources().getDisplayMetrics().density;
        FrameLayout root = activity.findViewById(R.id.root);
        weather = pill(activity, d);
        FrameLayout.LayoutParams wp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wp.gravity = Gravity.TOP | Gravity.LEFT;
        wp.leftMargin = (int) (215 * d);
        wp.topMargin = (int) (22 * d);
        root.addView(weather, wp);
        prayer = pill(activity, d);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.gravity = Gravity.TOP | Gravity.RIGHT;
        pp.rightMargin = (int) (56 * d);
        pp.topMargin = (int) (22 * d);
        root.addView(prayer, pp);
        weather.setText("Pondok Kelapa");
        prayer.setText("Prayer Times");
    }

    private TextView pill(Activity a, float d) {
        TextView t = new TextView(a);
        t.setTextColor(Color.WHITE);
        t.setTextSize(13f);
        t.setSingleLine(true);
        t.setFocusable(false);
        t.setPadding((int) (18 * d), (int) (9 * d), (int) (18 * d), (int) (9 * d));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x59FFFFFF, 0x26FFFFFF});
        bg.setCornerRadius(999f);
        bg.setStroke(Math.max(1, (int) d), 0x66FFFFFF);
        t.setBackground(bg);
        return t;
    }

    /** Next-prayer highlight: soft rounded green chip behind the text, not a square block. */
    private static final class RoundedHighlightSpan extends ReplacementSpan {
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        RoundedHighlightSpan() { bg.setColor(0xE62E9E63); }
        @Override public int getSize(Paint paint, CharSequence text, int start, int end,
                                     Paint.FontMetricsInt fm) {
            return Math.round(paint.measureText(text, start, end));
        }
        @Override public void draw(Canvas canvas, CharSequence text, int start, int end,
                                   float x, int top, int y, int bottom, Paint paint) {
            float w = paint.measureText(text, start, end);
            float padX = paint.getTextSize() * 0.42f, padY = paint.getTextSize() * 0.30f;
            RectF r = new RectF(x - padX, y - paint.getTextSize() - padY * 0.4f,
                    x + w + padX, y + padY);
            canvas.drawRoundRect(r, r.height() / 2f, r.height() / 2f, bg);
            int old = paint.getColor();
            paint.setColor(Color.WHITE);
            canvas.drawText(text, start, end, x, y, paint);
            paint.setColor(old);
        }
    }

    void refresh() {
        renderPrayer();
        long now = System.currentTimeMillis();
        if (now - lastFetch < 30 * 60_000L) return;
        lastFetch = now;
        new Thread(() -> {
            String[] t = fetchPrayer();
            String w = fetchWeather();
            main.post(() -> {
                if (t != null) { times = t; renderPrayer(); }
                if (w != null) weather.setText(w);
            });
        }, "info-pills").start();
    }

    private void renderPrayer() {
        if (times == null) return;
        int next = nextIndex();
        StringBuilder sb = new StringBuilder();
        int start = 0, end = 0;
        for (int i = 0; i < names.length; i++) {
            if (i > 0) sb.append("   ");
            if (i == next) start = sb.length();
            sb.append(names[i]).append(' ').append(times[i]);
            if (i == next) end = sb.length();
        }
        SpannableString s = new SpannableString(sb.toString());
        if (end > start) {
            s.setSpan(new RoundedHighlightSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new ForegroundColorSpan(Color.WHITE), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        prayer.setText(s);
    }

    private int nextIndex() {
        Calendar c = Calendar.getInstance();
        int now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        for (int i = 0; i < times.length; i++) {
            String[] p = times[i].split(":");
            if (p.length == 2) {
                int t = Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
                if (t > now) return i;
            }
        }
        return 0;
    }

    private String get(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            return sb.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private String[] fetchPrayer() {
        String date = new SimpleDateFormat("dd-MM-yyyy", Locale.US).format(new Date());
        String body = get("https://api.aladhan.com/v1/timings/" + date
                + "?latitude=" + LAT + "&longitude=" + LON + "&method=20&school=0&tune=0,3,0,4,2,3,3,0,0");
        if (body == null) return null;
        try {
            JSONObject t = new JSONObject(body).getJSONObject("data").getJSONObject("timings");
            return new String[]{clean(t.getString("Fajr")), clean(t.getString("Dhuhr")),
                    clean(t.getString("Asr")), clean(t.getString("Maghrib")), clean(t.getString("Isha"))};
        } catch (Exception e) {
            return null;
        }
    }

    private String clean(String s) {
        return s.length() >= 5 ? s.substring(0, 5) : s;
    }

    private String fetchWeather() {
        // BMKG public forecast for Pondok Kelapa village (adm4 31.75.07.1004), 3-hour slots.
        String body = get("https://api.bmkg.go.id/publik/prakiraan-cuaca?adm4=31.75.07.1004");
        if (body == null) return null;
        try {
            org.json.JSONArray days = new JSONObject(body).getJSONArray("data")
                    .getJSONObject(0).getJSONArray("cuaca");
            String now = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            JSONObject best = null;
            for (int i = 0; i < days.length(); i++) {
                org.json.JSONArray slots = days.getJSONArray(i);
                for (int j = 0; j < slots.length(); j++) {
                    JSONObject c = slots.getJSONObject(j);
                    if (c.getString("local_datetime").compareTo(now) <= 0) best = c;
                    else if (best == null) best = c;
                }
            }
            if (best == null) return null;
            int temp = best.getInt("t");
            int code = best.getInt("weather");
            String icon = code <= 1 ? "☀" : code <= 4 ? "⛅"
                    : code >= 95 ? "⛈" : code >= 60 ? "🌧" : "☁";
            return icon + " " + temp + "°C · Pondok Kelapa";
        } catch (Exception e) {
            return null;
        }
    }
}
