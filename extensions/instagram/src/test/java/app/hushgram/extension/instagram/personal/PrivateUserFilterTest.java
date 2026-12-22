/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.personal;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

public class PrivateUserFilterTest {

    @After
    public void restoreDefaults() {
        PrivateUserFilter.resetHashesForTests();
    }

    @Test
    public void matchesNormalizedUsernameBySha256() {
        String syntheticHash = PrivateUserFilter.sha256Hex("sample_account.1");
        PrivateUserFilter.setHashesForTests(syntheticHash, "");

        assertTrue(PrivateUserFilter.matchesUsername("sample_account.1"));
        assertTrue(PrivateUserFilter.matchesUsername("@SAMPLE_ACCOUNT.1"));
        assertTrue(PrivateUserFilter.matchesUsername("  @@Sample_Account.1  "));
        assertFalse(PrivateUserFilter.matchesUsername("other_account"));
        assertFalse(PrivateUserFilter.matchesUsername(""));
        assertFalse(PrivateUserFilter.matchesUsername(null));
    }

    @Test
    public void mentionsTargetFindsExactTokenInText() {
        String syntheticHash = PrivateUserFilter.sha256Hex("sample_account.1");
        PrivateUserFilter.setHashesForTests(syntheticHash, "");

        assertTrue(PrivateUserFilter.mentionsTarget("@sample_account.1 liked your photo"));
        assertTrue(PrivateUserFilter.mentionsTarget("New message from SAMPLE_ACCOUNT.1!"));
        assertFalse(PrivateUserFilter.mentionsTarget("sample_account.10 liked your photo"));
        assertFalse(PrivateUserFilter.mentionsTarget("nothing here"));
        assertFalse(PrivateUserFilter.mentionsTarget(null));
    }

    @Test
    public void matchesOptionalNumericUserId() {
        String idHash = PrivateUserFilter.sha256Hex("123456789");
        PrivateUserFilter.setHashesForTests("", idHash);

        assertTrue(PrivateUserFilter.matchesUserId("123456789"));
        assertTrue(PrivateUserFilter.matchesUserId(" 123456789 "));
        assertFalse(PrivateUserFilter.matchesUserId("987654321"));
        assertFalse(PrivateUserFilter.matchesUserId(null));
    }

    @Test
    public void defaultHashIsConfiguredAndDoesNotMatchUnrelatedNames() {
        assertTrue(PrivateUserFilter.isActive());
        assertFalse(PrivateUserFilter.matchesUsername("instagram"));
        assertFalse(PrivateUserFilter.matchesUsername("alice"));
    }
}

