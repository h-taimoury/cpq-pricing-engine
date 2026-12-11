package com.cpq.tenant;

import java.util.Optional;
import java.util.regex.Pattern;

public final class TenantContext {

    public static final String TENANT_HEADER = "X-Tenant-Id";
    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9-]{0,62}$");
    private static final ThreadLocal<String> CURRENT_TENANT = new ThreadLocal<>();

    private TenantContext() {}

    public static boolean isValidSlug(String candidate) {
        return candidate != null && SLUG_PATTERN.matcher(candidate).matches();
    }

    public static void setTenantId(String tenantId) {
        if (!isValidSlug(tenantId)) {
            throw new IllegalArgumentException("Invalid X-Tenant-Id slug format");
        }
        CURRENT_TENANT.set(tenantId);
    }

    public static Optional<String> getTenantId() {
        return Optional.ofNullable(CURRENT_TENANT.get());
    }

    public static String requireTenantId() {
        return getTenantId().orElseThrow(() -> new IllegalStateException("Missing X-Tenant-Id context"));
    }

    public static void clear() {
        CURRENT_TENANT.remove();
    }
}
