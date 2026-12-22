/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.personal;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.HashMap;

import app.hushgram.extension.shared.Utils;

/**
 * View-level safeguard for surfaces that bypass feed/model parsers (direct profile opens via link
 * or mention, live search/autocomplete rows, and suggestion lists). Uses only standard Android
 * view APIs so it remains stable across Instagram version updates.
 */
public final class PersonalScreenGuard {
    private static final String PROFILE_BAR_ID = "profile_action_bar";
    private static final String PROFILE_USERNAME_CONTAINER_ID = "action_bar_username_container";
    private static final int MAX_VIEWS = 1500;
    private static final long MIN_SCAN_INTERVAL_MS = 120L;

    private static final HashMap<String, Integer> RESOURCE_IDS = new HashMap<>();
    private static volatile boolean registered;
    private static WeakReference<Activity> activeActivity = new WeakReference<>(null);
    private static WeakReference<View> observedDecor = new WeakReference<>(null);
    private static long lastScanMs;

    private static final ViewTreeObserver.OnGlobalLayoutListener LAYOUT_LISTENER = PersonalScreenGuard::onLayout;

    private PersonalScreenGuard() {
    }

    public static void install(Context context) {
        try {
            if (registered || !(context instanceof Application) || !PrivateUserFilter.isActive()) return;
            if ("robolectric".equals(Build.FINGERPRINT)) return;
            registered = true;
            ((Application) context).registerActivityLifecycleCallbacks(new Lifecycle());
        } catch (Throwable ignored) {
        }
    }

    private static void onLayout() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastScanMs < MIN_SCAN_INTERVAL_MS) return;
        lastScanMs = now;
        Activity activity = activeActivity.get();
        View decor = observedDecor.get();
        if (activity == null || decor == null || activity.isFinishing() || activity.isDestroyed()) return;
        scanActivity(activity, decor);
    }

    static void scanActivity(Activity activity, View decor) {
        try {
            if (isTargetProfileOpen(activity, decor)) {
                View content = activity.findViewById(android.R.id.content);
                if (content != null) content.setVisibility(View.INVISIBLE);
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        activity.onBackPressed();
                    }
                });
                return;
            }
            hideMatchingListRows(decor);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isTargetProfileOpen(Activity activity, View decor) {
        int containerId = resolveId(activity, PROFILE_USERNAME_CONTAINER_ID);
        if (containerId != 0) {
            View container = decor.findViewById(containerId);
            if (container != null && container.isShown() && containsExactUsername(container)) return true;
        }
        int barId = resolveId(activity, PROFILE_BAR_ID);
        if (barId != 0) {
            View bar = decor.findViewById(barId);
            if (bar != null && bar.isShown() && containsExactUsername(bar)) return true;
        }
        return false;
    }

    private static boolean containsExactUsername(View root) {
        ArrayDeque<View> queue = new ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        while (!queue.isEmpty() && visited++ < 64) {
            View v = queue.poll();
            if (v instanceof TextView && !(v instanceof EditText)) {
                CharSequence text = ((TextView) v).getText();
                if (text != null && PrivateUserFilter.matchesUsername(text.toString())) return true;
            }
            if (v instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) v;
                for (int i = 0; i < group.getChildCount(); i++) {
                    queue.add(group.getChildAt(i));
                }
            }
        }
        return false;
    }

    private static void hideMatchingListRows(View decor) {
        ArrayDeque<View> queue = new ArrayDeque<>();
        queue.add(decor);
        int visited = 0;
        while (!queue.isEmpty() && visited++ < MAX_VIEWS) {
            View v = queue.poll();
            if (v == null || v.getVisibility() == View.GONE) continue;
            if (v instanceof TextView && !(v instanceof EditText)) {
                CharSequence text = ((TextView) v).getText();
                if (text != null && PrivateUserFilter.mentionsTarget(text)) {
                    View row = findEnclosingListRow(v);
                    if (row != null) {
                        hideRow(row);
                        continue;
                    }
                }
            }
            if (v instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) v;
                for (int i = 0; i < group.getChildCount(); i++) {
                    queue.add(group.getChildAt(i));
                }
            }
        }
    }

    @Nullable
    private static View findEnclosingListRow(View view) {
        View current = view;
        ViewParent parent = view.getParent();
        for (int depth = 0; parent instanceof ViewGroup && depth < 12; depth++) {
            String name = parent.getClass().getName();
            if (parent instanceof AdapterView || name.contains("RecyclerView")) {
                return current;
            }
            current = (View) parent;
            parent = current.getParent();
        }
        return null;
    }

    private static void hideRow(View row) {
        row.setVisibility(View.GONE);
        row.setClickable(false);
        row.setEnabled(false);
        row.setAlpha(0f);
        ViewGroup.LayoutParams params = row.getLayoutParams();
        if (params != null && params.height != 0) {
            params.height = 0;
            row.setLayoutParams(params);
        }
    }

    private static int resolveId(Context context, String name) {
        synchronized (RESOURCE_IDS) {
            Integer cached = RESOURCE_IDS.get(name);
            if (cached == null) {
                cached = context.getResources().getIdentifier(name, "id", Utils.resourcePackage(context));
                RESOURCE_IDS.put(name, cached);
            }
            return cached;
        }
    }

    private static void attach(Activity activity) {
        detach();
        View decor = activity.getWindow() == null ? null : activity.getWindow().peekDecorView();
        if (decor == null || !decor.getViewTreeObserver().isAlive()) return;
        activeActivity = new WeakReference<>(activity);
        observedDecor = new WeakReference<>(decor);
        decor.getViewTreeObserver().addOnGlobalLayoutListener(LAYOUT_LISTENER);
        lastScanMs = 0L;
        onLayout();
    }

    private static void detach() {
        View decor = observedDecor.get();
        if (decor != null && decor.getViewTreeObserver().isAlive()) {
            decor.getViewTreeObserver().removeOnGlobalLayoutListener(LAYOUT_LISTENER);
        }
        observedDecor = new WeakReference<>(null);
        activeActivity = new WeakReference<>(null);
    }

    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityResumed(@NonNull Activity activity) { attach(activity); }
        @Override public void onActivityPaused(@NonNull Activity activity) {
            if (activeActivity.get() == activity) detach();
        }
        @Override public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) { }
        @Override public void onActivityStarted(@NonNull Activity activity) { }
        @Override public void onActivityStopped(@NonNull Activity activity) { }
        @Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) { }
        @Override public void onActivityDestroyed(@NonNull Activity activity) { }
    }
}

