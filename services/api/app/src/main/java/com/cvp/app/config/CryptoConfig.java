package com.cvp.app.config;

import com.cvp.core.crypto.BlindIndex;
import com.cvp.core.crypto.DerivedDevKeyProvider;
import com.cvp.core.crypto.FieldCipher;
import com.cvp.core.crypto.TenantKeyProvider;
import java.util.Arrays;
import java.util.Base64;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class CryptoConfig {

    /**
     * [TODO prod] Replace with a KMS-backed envelope provider (tenant CMK wraps DEK). Cloud is not
     * chosen yet, so only the dev provider exists and the prod profile fails fast here.
     */
    @Bean
    TenantKeyProvider tenantKeyProvider(CryptoProperties props, Environment env) {
        if (env.getProperty("cvp.migrate-only", Boolean.class, false)) {
            return new TenantKeyProvider() { // migration Job: Flyway only, no data access
                public com.cvp.core.crypto.DataKey currentDataKey(com.cvp.core.tenancy.TenantId t) { throw unavailable(); }
                public com.cvp.core.crypto.DataKey dataKey(com.cvp.core.tenancy.TenantId t, int v) { throw unavailable(); }
                public javax.crypto.SecretKey blindIndexKey(com.cvp.core.tenancy.TenantId t) { throw unavailable(); }
            };
        }
        if (Arrays.asList(env.getActiveProfiles()).contains("prod")) {
            throw new IllegalStateException("No production key provider configured (KMS/HSM). Refusing to start with dev keys.");
        }
        if (props.devMasterKey() == null) throw new IllegalStateException("cvp.crypto.dev-master-key is required");
        return new DerivedDevKeyProvider(Base64.getDecoder().decode(props.devMasterKey()));
    }

    private static IllegalStateException unavailable() {
        return new IllegalStateException("keys unavailable in migrate-only mode");
    }

    @Bean
    FieldCipher fieldCipher(TenantKeyProvider keys) {
        return new FieldCipher(keys);
    }

    @Bean
    BlindIndex blindIndex(TenantKeyProvider keys) {
        return new BlindIndex(keys);
    }
}
