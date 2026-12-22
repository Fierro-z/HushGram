/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.personal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpstreamUpdateNotifierTest {

    @Test
    public void comparesSemanticVersionsCorrectly() {
        assertTrue(UpstreamUpdateNotifier.isNewerVersion("v0.0.27", "0.0.26"));
        assertTrue(UpstreamUpdateNotifier.isNewerVersion("0.1.0", "0.0.26"));
        assertTrue(UpstreamUpdateNotifier.isNewerVersion("1.0.0", "0.9.99"));
        assertFalse(UpstreamUpdateNotifier.isNewerVersion("v0.0.26", "0.0.26"));
        assertFalse(UpstreamUpdateNotifier.isNewerVersion("0.0.25", "0.0.26"));
        assertFalse(UpstreamUpdateNotifier.isNewerVersion("invalid", "0.0.26"));
        assertFalse(UpstreamUpdateNotifier.isNewerVersion(null, "0.0.26"));
    }

    @Test
    public void extractsTagNameFromGitHubReleaseJson() {
        assertEquals("v0.0.27",
                UpstreamUpdateNotifier.extractTagName("{\"id\":1,\"tag_name\":\"v0.0.27\",\"draft\":false}"));
        assertNull(UpstreamUpdateNotifier.extractTagName("{\"id\":1}"));
        assertNull(UpstreamUpdateNotifier.extractTagName(null));
    }

    @Test
    public void respects24HourCheckAndDismissCooldowns() {
        long day = UpstreamUpdateNotifier.CHECK_INTERVAL_MS;
        assertTrue(UpstreamUpdateNotifier.shouldCheck(0L, 1000L));
        assertFalse(UpstreamUpdateNotifier.shouldCheck(1000L, 1000L + day - 1L));
        assertTrue(UpstreamUpdateNotifier.shouldCheck(1000L, 1000L + day));

        assertTrue(UpstreamUpdateNotifier.shouldNotify("v0.0.27", null, 0L, 1000L));
        assertFalse(UpstreamUpdateNotifier.shouldNotify("v0.0.27", "v0.0.27", 1000L, 1000L + day - 1L));
        assertTrue(UpstreamUpdateNotifier.shouldNotify("v0.0.27", "v0.0.27", 1000L, 1000L + day));
        assertTrue(UpstreamUpdateNotifier.shouldNotify("v0.0.28", "v0.0.27", 1000L, 2000L));
    }
}

