package com.cvp.app.tenancy;

import com.cvp.core.tenancy.TenantContext;
import java.util.Optional;

/** Request-scoped tenant. Set only by {@link TenantResolverInterceptor} from the verified token. */
public final class TenantHolder {
    private static final ThreadLocal<TenantContext> CURRENT = new ThreadLocal<>();

    private TenantHolder() {}

    public static void set(TenantContext ctx) {
        CURRENT.set(ctx);
    }

    public static Optional<TenantContext> current() {
        return Optional.ofNullable(CURRENT.get());
    }

    public static TenantContext require() {
        TenantContext c = CURRENT.get();
        if (c == null) throw new IllegalStateException("no tenant bound to this thread");
        return c;
    }

    public static void clear() {
        CURRENT.remove();
    }

    /** Runs work as a tenant (jobs, tests). Restores the previous binding afterwards. */
    public static <T> T runAs(TenantContext ctx, java.util.function.Supplier<T> work) {
        TenantContext prev = CURRENT.get();
        CURRENT.set(ctx);
        try {
            return work.get();
        } finally {
            if (prev == null) CURRENT.remove(); else CURRENT.set(prev);
        }
    }
}
