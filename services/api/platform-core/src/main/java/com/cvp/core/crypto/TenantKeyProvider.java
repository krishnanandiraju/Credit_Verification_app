package com.cvp.core.crypto;

import com.cvp.core.tenancy.TenantId;
import javax.crypto.SecretKey;

/**
 * Supplies per-tenant keys. Production: tenant CMK in KMS wraps the DEK (envelope). Keys from one
 * tenant must never decrypt another tenant's data.
 */
public interface TenantKeyProvider {
    DataKey currentDataKey(TenantId tenant);

    DataKey dataKey(TenantId tenant, int version);

    /** HMAC key for blind indexes. Separate from the DEK. */
    SecretKey blindIndexKey(TenantId tenant);
}
