package com.cpq.webhook;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class HmacSignature {

    public static final String SIGNATURE_HEADER = "X-CPQ-Signature";
    public static final long DEFAULT_TOLERANCE_SECONDS = 300L;

    private static final String HMAC_ALGO = "HmacSHA256";

    private HmacSignature() {}

    public static String sign(String secret, long epochSeconds, String rawBody) {
        String signedPayload = epochSeconds + "." + rawBody;
        String digestHex = hmacSha256Hex(secret, signedPayload);
        return "t=" + epochSeconds + ",v1=" + digestHex;
    }

    public static boolean verify(
            String secret,
            String signatureHeader,
            String rawBody,
            long nowEpochSeconds,
            long toleranceSeconds
    ) {
        if (secret == null || secret.isBlank() || signatureHeader == null || signatureHeader.isBlank() || rawBody == null) {
            return false;
        }
        Long timestamp = null;
        String receivedV1 = null;
        for (String part : signatureHeader.split(",")) {
            String trimmed = part.trim();
            int eq = trimmed.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = trimmed.substring(0, eq).trim();
            String val = trimmed.substring(eq + 1).trim();
            if ("t".equals(key)) {
                try {
                    timestamp = Long.parseLong(val);
                } catch (NumberFormatException ignored) {
                    return false;
                }
            } else if ("v1".equals(key)) {
                receivedV1 = val;
            }
        }
        if (timestamp == null || receivedV1 == null || receivedV1.isEmpty()) {
            return false;
        }
        if (Math.abs(nowEpochSeconds - timestamp) > toleranceSeconds) {
            return false;
        }
        String expectedHex = hmacSha256Hex(secret, timestamp + "." + rawBody);
        return MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.UTF_8),
                receivedV1.getBytes(StandardCharsets.UTF_8)
        );
    }

    public static String hmacSha256Hex(String secret, String message) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGO);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGO));
            byte[] raw = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(raw);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 signing failed", e);
        }
    }
}
