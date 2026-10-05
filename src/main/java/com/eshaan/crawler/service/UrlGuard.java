package com.eshaan.crawler.service;

import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;

/**
 * The crawler's SSRF guard.
 *
 * <p>A crawler fetches whatever URL it is handed. Without a guard, someone could point it
 * at {@code http://localhost:8080/actuator}, a cloud metadata address such as
 * {@code http://169.254.169.254/}, or any machine on the private network - and read the
 * answer back out of the stored pages. So every URL (seeds, discovered links, and each
 * redirect hop) must pass {@link #check} first:
 * <ul>
 *   <li>only {@code http} and {@code https}</li>
 *   <li>a real host, and no embedded {@code user:password@}</li>
 *   <li>the host must not resolve to a loopback, link-local, private, multicast or
 *       otherwise internal address</li>
 * </ul>
 *
 * <p>Known limit: the host is resolved here and again by the HTTP client, so a hostile DNS
 * server could answer differently the second time ("DNS rebinding"). Closing that gap needs
 * the HTTP client to connect to the exact address validated here.
 */
public final class UrlGuard {

    private final boolean allowPrivateAddresses;

    public UrlGuard(boolean allowPrivateAddresses) {
        this.allowPrivateAddresses = allowPrivateAddresses;
    }

    /**
     * @return the parsed URI when the URL is acceptable
     * @throws UrlRejectedException otherwise
     */
    public URI check(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            throw new UrlRejectedException("not a valid URL: " + url);
        }

        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new UrlRejectedException("only http and https URLs are allowed: " + url);
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new UrlRejectedException("URL has no host: " + url);
        }
        if (uri.getUserInfo() != null) {
            throw new UrlRejectedException("URLs with embedded credentials are not allowed: " + url);
        }

        if (!allowPrivateAddresses) {
            InetAddress[] addresses;
            try {
                addresses = InetAddress.getAllByName(host);
            } catch (UnknownHostException e) {
                throw new UrlRejectedException("cannot resolve host: " + host);
            }
            for (InetAddress address : addresses) {
                if (isInternal(address)) {
                    throw new UrlRejectedException("host resolves to a private or internal address: " + host);
                }
            }
        }
        return uri;
    }

    static boolean isInternal(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                || a.isSiteLocalAddress() || a.isMulticastAddress()) {
            return true;
        }
        byte[] b = a.getAddress();
        if (b.length == 4) {
            int first = b[0] & 0xFF;
            int second = b[1] & 0xFF;
            return first == 0                                   // 0.0.0.0/8 "this network"
                    || (first == 100 && second >= 64 && second <= 127);   // 100.64.0.0/10 carrier-grade NAT
        }
        return b.length == 16 && (b[0] & 0xFE) == 0xFC;         // fc00::/7 IPv6 unique-local
    }
}
