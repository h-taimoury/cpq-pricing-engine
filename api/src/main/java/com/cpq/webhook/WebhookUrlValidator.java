package com.cpq.webhook;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

public final class WebhookUrlValidator {

    public static final String INTERNAL_MOCK_PATH = "/internal/mock-crm";

    private WebhookUrlValidator() {}

    public static boolean isInternalMockCrm(URI uri) {
        if (uri == null || uri.getHost() == null || uri.getPath() == null) {
            return false;
        }
        String host = uri.getHost().toLowerCase();
        boolean isLoopbackHost = "127.0.0.1".equals(host) || "localhost".equals(host);
        return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                && isLoopbackHost
                && INTERNAL_MOCK_PATH.equals(uri.getPath());
    }

    public static URI validate(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Webhook URL must not be blank");
        }
        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Malformed webhook URL: " + rawUrl);
        }

        String scheme = uri.getScheme();
        if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("Webhook URL scheme must be http or https");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Webhook URL must include a valid host");
        }

        if (isInternalMockCrm(uri)) {
            return uri;
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException ex) {
            throw new IllegalArgumentException("Webhook host could not be resolved: " + host);
        }

        for (InetAddress address : addresses) {
            if (isDisallowedAddress(address)) {
                throw new IllegalArgumentException(
                        "SSRF protection blocked webhook target host '" + host + "' (" + address.getHostAddress() + ")"
                );
            }
        }
        return uri;
    }

    static boolean isDisallowedAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int b0 = Byte.toUnsignedInt(bytes[0]);
            int b1 = Byte.toUnsignedInt(bytes[1]);
            if (b0 == 0 || b0 == 10 || b0 == 127) {
                return true;
            }
            if (b0 == 100 && b1 >= 64 && b1 <= 127) {
                return true;
            }
            if (b0 == 169 && b1 == 254) {
                return true;
            }
            if (b0 == 172 && b1 >= 16 && b1 <= 31) {
                return true;
            }
            if (b0 == 192 && b1 == 168) {
                return true;
            }
        } else if (bytes.length == 16) {
            int firstByte = Byte.toUnsignedInt(bytes[0]);
            if ((firstByte & 0xFE) == 0xFC) {
                return true;
            }
        }
        return false;
    }
}
