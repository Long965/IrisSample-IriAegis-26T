package com.iritech.irissample.sync.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

/** Exercises the exact normalizer used by the factory with release policy. */
public class ReleaseTransportPolicyTest {
    @Test public void releaseRejectsMissingUrl() {
        assertThrows(IllegalArgumentException.class,
                () -> SyncApiFactory.normalizeAndValidateBaseUrl(null, false));
    }

    @Test public void releaseRejectsBlankUrl() {
        assertThrows(IllegalArgumentException.class,
                () -> SyncApiFactory.normalizeAndValidateBaseUrl("  ", false));
    }

    @Test public void releaseRejectsExplicitHttp() {
        assertThrows(IllegalArgumentException.class,
                () -> SyncApiFactory.normalizeAndValidateBaseUrl("http://127.0.0.1:5000", false));
    }

    @Test public void releaseRejectsImplicitHttp() {
        assertThrows(IllegalArgumentException.class,
                () -> SyncApiFactory.normalizeAndValidateBaseUrl("example.invalid", false));
    }

    @Test public void releaseAcceptsHttpsAndNormalizesApiSuffix() {
        assertEquals("https://example.invalid/",
                SyncApiFactory.normalizeAndValidateBaseUrl("https://example.invalid/api/v1/", false));
    }

    @Test public void debugRetainsLocalDevelopmentDefaults() {
        assertEquals("http://127.0.0.1:5000/",
                SyncApiFactory.normalizeAndValidateBaseUrl(null, true));
        assertEquals("http://10.0.2.2:5000/",
                SyncApiFactory.normalizeAndValidateBaseUrl("10.0.2.2:5000/api/v1", true));
    }
}
