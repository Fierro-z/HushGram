/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.personal;

import android.app.Notification;
import android.os.Build;
import android.os.Bundle;

import androidx.annotation.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Local-only one-way account filter matched by SHA-256 so the target handle never appears in
 * plaintext in the public repository. Never invokes any server-side block or restrict call.
 */
public final class PrivateUserFilter {
    static final String DEFAULT_TARGET_USERNAME_SHA256 =
            "d190f129bd5149fd9842f53066ef5b7be8499aa5a795cc044cf163cbd0580f8b";

    // Optional numeric Instagram user id SHA-256; leave empty if filtering by username only.
    static final String DEFAULT_TARGET_USER_ID_SHA256 = "";

    private static final int MAX_USERNAME_LENGTH = 30;
    private static final int CACHE_LIMIT = 512;
    private static final int MAX_OBJECT_DEPTH = 2;
    private static final int MAX_OBJECT_VISITS = 32;

    private static volatile String targetUsernameHash = DEFAULT_TARGET_USERNAME_SHA256;
    private static volatile String targetUserIdHash = DEFAULT_TARGET_USER_ID_SHA256;
    private static volatile boolean testOverride;

    private static final ConcurrentHashMap<String, Boolean> USERNAME_CACHE = new ConcurrentHashMap<>();

    private PrivateUserFilter() {
    }

    public static boolean isActive() {
        String u = targetUsernameHash;
        String id = targetUserIdHash;
        return (u != null && !u.isEmpty()) || (id != null && !id.isEmpty());
    }

    /** True on real devices (or when overridden in tests), keeping upstream Robolectric tests isolated. */
    public static boolean isRuntimeEnforced() {
        if (testOverride) return isActive();
        if ("robolectric".equals(Build.FINGERPRINT)) return false;
        return isActive();
    }

    /** True when [candidate] normalizes to the hashed target username. */
    public static boolean matchesUsername(@Nullable String candidate) {
        String target = targetUsernameHash;
        if (candidate == null || target == null || target.isEmpty()) return false;
        String normalized = normalizeUsername(candidate);
        if (normalized == null) return false;
        Boolean cached = USERNAME_CACHE.get(normalized);
        if (cached != null) return cached;
        boolean matched = target.equals(sha256Hex(normalized));
        if (USERNAME_CACHE.size() >= CACHE_LIMIT) USERNAME_CACHE.clear();
        USERNAME_CACHE.put(normalized, matched);
        return matched;
    }

    /** True when [candidate] matches the optional hashed numeric user id. */
    public static boolean matchesUserId(@Nullable String candidate) {
        String target = targetUserIdHash;
        if (candidate == null || target == null || target.isEmpty()) return false;
        String trimmed = candidate.trim();
        if (trimmed.isEmpty()) return false;
        return target.equals(sha256Hex(trimmed));
    }

    /** True when [text] contains a username-shaped token matching the target hash. */
    public static boolean mentionsTarget(@Nullable CharSequence text) {
        if (text == null || !isActive()) return false;
        int len = text.length();
        int start = -1;
        for (int i = 0; i <= len; i++) {
            boolean wordChar = i < len && isUsernameChar(text.charAt(i));
            if (wordChar) {
                if (start < 0) start = i;
            } else if (start >= 0) {
                int tokenLen = i - start;
                if (tokenLen > 0 && tokenLen <= MAX_USERNAME_LENGTH) {
                    if (matchesUsername(text.subSequence(start, i).toString())) return true;
                }
                start = -1;
            }
        }
        return false;
    }

    /** True when an Android notification's title, body, ticker or lines mention the target handle. */
    public static boolean matchesNotification(@Nullable Notification notification) {
        if (notification == null || !isActive()) return false;
        try {
            if (mentionsTarget(notification.tickerText)) return true;
            Bundle extras = notification.extras;
            if (extras == null) return false;
            if (mentionsTarget(extras.getCharSequence(Notification.EXTRA_TITLE))) return true;
            if (mentionsTarget(extras.getCharSequence(Notification.EXTRA_TEXT))) return true;
            if (mentionsTarget(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))) return true;
            if (mentionsTarget(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))) return true;
            if (mentionsTarget(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))) return true;
            if (mentionsTarget(extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))) return true;
            CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null) {
                for (CharSequence line : lines) {
                    if (mentionsTarget(line)) return true;
                }
            }
        } catch (Throwable ignored) {
            // Never let a malformed notification break Instagram's notification dispatch.
        }
        return false;
    }

    /** Shallow bounded field scan for Instagram model objects without hardcoding obfuscated names. */
    public static boolean matchesObject(@Nullable Object obj) {
        if (obj == null || !isActive()) return false;
        try {
            return scan(obj, 0, new IdentityHashMap<>());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean scan(Object value, int depth, Map<Object, Boolean> seen) {
        if (value == null || depth > MAX_OBJECT_DEPTH || seen.size() >= MAX_OBJECT_VISITS) return false;
        if (value instanceof CharSequence) return mentionsTarget((CharSequence) value);
        if (seen.put(value, Boolean.TRUE) != null) return false;
        if (value instanceof Collection) {
            for (Object item : (Collection<?>) value) {
                if (seen.size() >= MAX_OBJECT_VISITS) return false;
                if (scan(item, depth + 1, seen)) return true;
            }
            return false;
        }
        Class<?> type = value.getClass();
        if (!isInstagramClass(type)) return false;
        for (Class<?> level = type; level != null && isInstagramClass(level); level = level.getSuperclass()) {
            for (Field field : level.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                Object fieldValue;
                try {
                    field.setAccessible(true);
                    fieldValue = field.get(value);
                } catch (Throwable unreadable) {
                    continue;
                }
                if (fieldValue instanceof CharSequence) {
                    if (mentionsTarget((CharSequence) fieldValue)) return true;
                } else if (depth < MAX_OBJECT_DEPTH && fieldValue != null && isInstagramClass(fieldValue.getClass())) {
                    if (scan(fieldValue, depth + 1, seen)) return true;
                }
            }
        }
        return false;
    }

    private static boolean isInstagramClass(Class<?> type) {
        if (type.isArray() || type.isEnum() || type.isPrimitive()) return false;
        String name = type.getName();
        if ("com.instagram.common.session.UserSession".equals(name)) return false;
        return name.startsWith("X.") || name.startsWith("com.instagram.");
    }

    @Nullable
    static String normalizeUsername(@Nullable String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        while (trimmed.startsWith("@")) trimmed = trimmed.substring(1).trim();
        if (trimmed.isEmpty() || trimmed.length() > MAX_USERNAME_LENGTH) return null;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lower.length(); i++) {
            if (!isUsernameChar(lower.charAt(i))) return null;
        }
        return lower;
    }

    private static boolean isUsernameChar(char c) {
        return (c >= 'a' && c <= 'z')
                || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9')
                || c == '.'
                || c == '_';
    }

    static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            char[] hex = new char[digest.length * 2];
            final char[] digits = "0123456789abcdef".toCharArray();
            for (int i = 0; i < digest.length; i++) {
                int v = digest[i] & 0xFF;
                hex[i * 2] = digits[v >>> 4];
                hex[i * 2 + 1] = digits[v & 0x0F];
            }
            return new String(hex);
        } catch (NoSuchAlgorithmException impossible) {
            return "";
        }
    }

    static void setHashesForTests(String usernameHash, String userIdHash) {
        targetUsernameHash = usernameHash == null ? "" : usernameHash;
        targetUserIdHash = userIdHash == null ? "" : userIdHash;
        testOverride = true;
        USERNAME_CACHE.clear();
    }

    static void resetHashesForTests() {
        targetUsernameHash = DEFAULT_TARGET_USERNAME_SHA256;
        targetUserIdHash = DEFAULT_TARGET_USER_ID_SHA256;
        testOverride = false;
        USERNAME_CACHE.clear();
    }
}
