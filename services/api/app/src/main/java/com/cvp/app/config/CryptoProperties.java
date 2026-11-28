package com.cvp.app.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** devMasterKey: base64, >= 32 bytes. DEV/TEST only; refused when the prod profile is active. */
@ConfigurationProperties("cvp.crypto")
public record CryptoProperties(String devMasterKey) {}
