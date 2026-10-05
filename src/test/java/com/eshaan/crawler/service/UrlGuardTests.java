package com.eshaan.crawler.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The SSRF guard, with the private-address block ON (as in production). */
class UrlGuardTests {

    private final UrlGuard guard = new UrlGuard(false);

    @Test
    void rejectsLoopbackAndInternalAddresses() {
        for (String url : List.of(
                "http://127.0.0.1/",
                "http://127.0.0.1:8080/actuator",
                "http://localhost/",
                "http://[::1]/",
                "http://0.0.0.0/",
                "http://10.0.0.5/admin",
                "http://172.16.4.2/",
                "http://192.168.1.1/",
                "http://169.254.169.254/latest/meta-data/",   // cloud metadata service
                "http://100.64.0.1/",                         // carrier-grade NAT
                "http://[fd00::1]/")) {                       // IPv6 unique-local
            assertThrows(UrlRejectedException.class, () -> guard.check(url), url);
        }
    }

    @Test
    void rejectsOtherSchemesAndMalformedUrls() {
        for (String url : List.of(
                "file:///etc/passwd",
                "ftp://example.com/file",
                "javascript:alert(1)",
                "gopher://example.com/",
                "http:///no-host",
                "http://user:secret@8.8.8.8/",
                "not a url")) {
            assertThrows(UrlRejectedException.class, () -> guard.check(url), url);
        }
    }

    @Test
    void acceptsPublicAddresses() {
        // Literal public IPs, so the test needs no DNS lookup.
        assertDoesNotThrow(() -> guard.check("http://8.8.8.8/"));
        assertDoesNotThrow(() -> guard.check("https://1.1.1.1:8443/path?q=1"));
    }

    @Test
    void privateBlockCanBeSwitchedOffForLocalDevelopment() {
        UrlGuard permissive = new UrlGuard(true);

        assertDoesNotThrow(() -> permissive.check("http://127.0.0.1:8080/"));
        assertThrows(UrlRejectedException.class, () -> permissive.check("file:///etc/passwd"),
                "scheme rules still apply");
    }
}
