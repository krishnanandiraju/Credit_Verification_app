package com.cvp.app.providers;

import com.cvp.adapters.aa.setu.SetuAaAdapter;
import com.cvp.adapters.bureau.cibil.CibilBureauAdapter;
import com.cvp.adapters.kyc.protean.ProteanPanAdapter;
import com.cvp.adapters.sandbox.aa.SandboxAaFiu;
import com.cvp.adapters.sandbox.aadhaar.SandboxAadhaarProvider;
import com.cvp.adapters.sandbox.bureau.SandboxBureauAdapter;
import com.cvp.adapters.sandbox.bureau.SandboxConsumerBureauAdapter;
import com.cvp.adapters.sandbox.kyc.SandboxKycProvider;
import com.cvp.adapters.sandbox.sms.SandboxSmsGateway;
import com.cvp.core.adapter.ExternalCheckAdapter;
import com.cvp.core.adapter.ProviderId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class AdapterRegistry {
    private final Map<ProviderId, ExternalCheckAdapter<?, ?>> adapters = new EnumMap<>(ProviderId.class);

    public AdapterRegistry(ProteanPanAdapter proteanPan, SetuAaAdapter setuAa) {
        List.<ExternalCheckAdapter<?, ?>>of(new SandboxBureauAdapter(), new CibilBureauAdapter(), new SandboxKycProvider(),
                        new SandboxAadhaarProvider(), new SandboxAaFiu(), new SandboxSmsGateway(),
                        new SandboxConsumerBureauAdapter(), proteanPan, setuAa)
                .forEach(a -> adapters.put(a.provider(), a));
    }

    public Optional<ExternalCheckAdapter<?, ?>> find(ProviderId id) {
        return Optional.ofNullable(adapters.get(id));
    }

    public Map<ProviderId, ExternalCheckAdapter<?, ?>> all() {
        return Map.copyOf(adapters);
    }
}
