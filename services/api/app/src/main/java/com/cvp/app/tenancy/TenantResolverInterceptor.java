package com.cvp.app.tenancy;

import com.cvp.core.tenancy.DeploymentEnvironment;
import com.cvp.core.tenancy.TenantContext;
import com.cvp.core.tenancy.TenantId;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Binds the tenant from the verified JWT's {@code tenant_id} claim (Keycloak realm per bank maps it).
 * Never from a header or path. Unknown or suspended tenant = 403.
 */
@Component
public class TenantResolverInterceptor implements HandlerInterceptor {
    public static final String TENANT_CLAIM = "tenant_id";
    private final TenantRegistry registry;

    public TenantResolverInterceptor(TenantRegistry registry) {
        this.registry = registry;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws Exception {
        if (!(SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt)) {
            return true; // unauthenticated endpoints (health) carry no tenant
        }
        String claim = jwt.getToken().getClaimAsString(TENANT_CLAIM);
        TenantId id;
        try {
            id = TenantId.of(claim);
        } catch (RuntimeException e) {
            res.sendError(HttpServletResponse.SC_FORBIDDEN, "token has no valid tenant");
            return false;
        }
        var tenant = registry.find(id).filter(TenantRegistry.Tenant::active);
        if (tenant.isEmpty()) {
            res.sendError(HttpServletResponse.SC_FORBIDDEN, "tenant unknown or suspended");
            return false;
        }
        // The token must come from this bank's own realm. Production tenants must have an issuer pinned.
        String pinned = tenant.get().oidcIssuer();
        String iss = jwt.getToken().getIssuer() == null ? null : jwt.getToken().getIssuer().toString();
        boolean issuerOk = pinned == null ? tenant.get().environment() != DeploymentEnvironment.PRODUCTION : pinned.equals(iss);
        if (!issuerOk) {
            res.sendError(HttpServletResponse.SC_FORBIDDEN, "token issuer does not match tenant");
            return false;
        }
        TenantHolder.set(new TenantContext(id, jwt.getName(), tenant.get().environment()));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
        TenantHolder.clear();
    }
}
