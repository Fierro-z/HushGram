/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.personal;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.hushgram.extension.shared.Utils;

/**
 * Checks SysAdminDoc/HushGram once every 24 hours in the background and alerts outside the feed
 * (high-visibility Android notification, falling back to a dismissible startup dialog) when a
 * newer upstream release is available so the fork can be synced.
 */
public final class UpstreamUpdateNotifier {
    static final String BASE_UPSTREAM_VERSION = "0.0.26";
    static final String UPSTREAM_RELEASES_API =
            "https://api.github.com/repos/SysAdminDoc/HushGram/releases/latest";
    static final String FORK_URL = "https://github.com/Fierro-z/HushGram";

    static final String PREFS_NAME = "hushgram_personal_update";
    static final String KEY_LAST_CHECK_MS = "last_check_ms";
    static final String KEY_DISMISSED_TAG = "dismissed_tag";
    static final String KEY_DISMISSED_AT_MS = "dismissed_at_ms";

    // Uses HushGram's own channel prefix so NotificationGroups never mutes or regroups it.
    static final String CHANNEL_ID = "hushgram_upstream_updates";
    private static final int NOTIFICATION_ID = 47624;
    static final long CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L;
    private static final int TIMEOUT_MS = 5000;

    private static final Pattern TAG_NAME_PATTERN = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]+)\"");

    private static volatile boolean registered;
    private static volatile boolean checkedThisProcess;
    private static WeakReference<Activity> currentActivity = new WeakReference<>(null);

    private UpstreamUpdateNotifier() {
    }

    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application)) return;
            if ("robolectric".equals(Build.FINGERPRINT)) return;
            registered = true;
            ((Application) context).registerActivityLifecycleCallbacks(new Lifecycle());
        } catch (Throwable ignored) {
        }
    }

    private static void triggerCheckOnce(Activity activity) {
        if (checkedThisProcess) return;
        checkedThisProcess = true;
        Context app = activity.getApplicationContext();
        Utils.runOnBackgroundThread(() -> checkNow(app));
    }

    private static void checkNow(Context app) {
        try {
            SharedPreferences prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            long now = System.currentTimeMillis();
            if (!shouldCheck(prefs.getLong(KEY_LAST_CHECK_MS, 0L), now)) return;
            prefs.edit().putLong(KEY_LAST_CHECK_MS, now).apply();

            String latestTag = fetchLatestTag();
            if (latestTag == null || !isNewerVersion(latestTag, BASE_UPSTREAM_VERSION)) return;

            String dismissedTag = prefs.getString(KEY_DISMISSED_TAG, null);
            long dismissedAt = prefs.getLong(KEY_DISMISSED_AT_MS, 0L);
            if (!shouldNotify(latestTag, dismissedTag, dismissedAt, now)) return;

            if (!postNotification(app, latestTag)) {
                Utils.runOnMainThread(() -> showFallbackDialog(app, prefs, latestTag));
            }
        } catch (Throwable ignored) {
            // Network errors and API rate limits fail silently so Instagram is never disrupted.
        }
    }

    static boolean shouldCheck(long lastCheckMs, long nowMs) {
        return lastCheckMs <= 0L || (nowMs - lastCheckMs) >= CHECK_INTERVAL_MS;
    }

    static boolean shouldNotify(String latestTag, @Nullable String dismissedTag, long dismissedAtMs, long nowMs) {
        if (latestTag == null || latestTag.isEmpty()) return false;
        if (!latestTag.equals(dismissedTag)) return true;
        return dismissedAtMs <= 0L || (nowMs - dismissedAtMs) >= CHECK_INTERVAL_MS;
    }

    /** Compares dotted numeric versions such as "v0.0.27" > "0.0.26". */
    public static boolean isNewerVersion(@Nullable String remote, @Nullable String current) {
        int[] r = parseVersion(remote);
        int[] c = parseVersion(current);
        if (r == null || c == null) return false;
        int len = Math.max(r.length, c.length);
        for (int i = 0; i < len; i++) {
            int rv = i < r.length ? r[i] : 0;
            int cv = i < c.length ? c[i] : 0;
            if (rv != cv) return rv > cv;
        }
        return false;
    }

    @Nullable
    static int[] parseVersion(@Nullable String raw) {
        if (raw == null) return null;
        String clean = raw.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) clean = clean.substring(1);
        int dash = clean.indexOf('-');
        if (dash >= 0) clean = clean.substring(0, dash);
        if (clean.isEmpty()) return null;
        String[] parts = clean.split("\\.");
        int[] nums = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                nums[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return nums;
    }

    @Nullable
    static String extractTagName(@Nullable String json) {
        if (json == null || json.isEmpty()) return null;
        Matcher m = TAG_NAME_PATTERN.matcher(json);
        return m.find() ? m.group(1) : null;
    }

    @Nullable
    private static String fetchLatestTag() {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(UPSTREAM_RELEASES_API).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "HushGram-Fork-Update-Check");
            if (conn.getResponseCode() != 200) return null;
            StringBuilder body = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null && body.length() < 16384) {
                    body.append(line);
                }
            }
            return extractTagName(body.toString());
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean postNotification(Context app, String latestTag) {
        try {
            NotificationManager nm = (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || !nm.areNotificationsEnabled()) return false;
            if (Build.VERSION.SDK_INT >= 33
                    && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID, "HushGram fork updates", NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription("Alerts when SysAdminDoc/HushGram releases a new version.");
                nm.createNotificationChannel(channel);
            }

            Intent openFork = new Intent(Intent.ACTION_VIEW, Uri.parse(FORK_URL));
            openFork.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pending = PendingIntent.getActivity(app, 0, openFork, flags);

            String title = "Actualización de HushGram disponible (" + latestTag + ")";
            String text = "Tu fork está en v" + BASE_UPSTREAM_VERSION
                    + ". Toca para abrir Fierro-z/HushGram y actualizar.";

            Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(app, CHANNEL_ID)
                    : new Notification.Builder(app);
            Notification notification = builder
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true)
                    .setContentIntent(pending)
                    .build();

            nm.notify(NOTIFICATION_ID, notification);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void showFallbackDialog(Context app, SharedPreferences prefs, String latestTag) {
        try {
            Activity activity = currentActivity.get();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
            new AlertDialog.Builder(activity)
                    .setTitle("Actualización de HushGram disponible")
                    .setMessage("HushGram original publicó " + latestTag
                            + " (tu fork usa v" + BASE_UPSTREAM_VERSION
                            + "). Sincroniza tu fork en GitHub para compilar la nueva versión.")
                    .setPositiveButton("Abrir mi fork", (d, w) -> {
                        Intent openFork = new Intent(Intent.ACTION_VIEW, Uri.parse(FORK_URL));
                        openFork.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        app.startActivity(openFork);
                    })
                    .setNegativeButton("Más tarde", (d, w) -> prefs.edit()
                            .putString(KEY_DISMISSED_TAG, latestTag)
                            .putLong(KEY_DISMISSED_AT_MS, System.currentTimeMillis())
                            .apply())
                    .show();
        } catch (Throwable ignored) {
        }
    }

    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(@NonNull Activity activity) {
            currentActivity = new WeakReference<>(activity);
            triggerCheckOnce(activity);
        }

        @Override public void onActivityPaused(@NonNull Activity activity) {
            if (currentActivity.get() == activity) currentActivity = new WeakReference<>(null);
        }

        @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) { }
        @Override public void onActivityStarted(@NonNull Activity activity) { }
        @Override public void onActivityStopped(@NonNull Activity activity) { }
        @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) { }
        @Override public void onActivityDestroyed(@NonNull Activity activity) { }
    }
}

