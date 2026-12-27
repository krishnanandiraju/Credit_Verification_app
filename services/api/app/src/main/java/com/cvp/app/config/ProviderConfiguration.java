package com.cvp.app.config;

import com.cvp.adapters.aa.setu.SetuAaAdapter;
import com.cvp.adapters.kyc.protean.ProteanPanAdapter;
import com.cvp.core.adapter.ProviderEndpoint;
import com.cvp.core.adapter.VendorHttp;
import com.cvp.core.tenancy.DeploymentEnvironment;
import java.time.Clock;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class ProviderConfiguration {

    @Bean
    VendorHttp vendorHttp() {
        return new VendorHttp();
    }

    @Bean
    ProteanPanAdapter proteanPanAdapter(ProviderProperties p, VendorHttp http, Clock clock, Environment env) {
        Map<DeploymentEnvironment, ProviderEndpoint> m = new EnumMap<>(DeploymentEnvironment.class);
        if (simulated(p, env)) m.put(DeploymentEnvironment.SANDBOX, new ProviderEndpoint(p.simulatorUrl(), true));
        m.put(DeploymentEnvironment.UAT, new ProviderEndpoint(p.protean().uat(), false));
        m.put(DeploymentEnvironment.PRODUCTION, new ProviderEndpoint(p.protean().production(), false));
        return new ProteanPanAdapter(m, http, clock);
    }

    @Bean
    SetuAaAdapter setuAaAdapter(ProviderProperties p, VendorHttp http, Environment env) {
        ProviderEndpoint login = new ProviderEndpoint(p.setu().login(), false);
        SetuAaAdapter.Endpoints sandbox = new SetuAaAdapter.Endpoints(new ProviderEndpoint(p.setu().sandbox(), false), login);
        if (simulated(p, env)) {
            ProviderEndpoint sim = new ProviderEndpoint(p.simulatorUrl(), true);
            sandbox = new SetuAaAdapter.Endpoints(sim, new ProviderEndpoint(sim.resolve("/setu/login"), true));
        }
        return new SetuAaAdapter(Map.of(DeploymentEnvironment.SANDBOX, sandbox, DeploymentEnvironment.PRODUCTION,
                new SetuAaAdapter.Endpoints(new ProviderEndpoint(p.setu().production(), false), login)), http);
    }

    private static boolean simulated(ProviderProperties p, Environment env) {
        if (p.simulatorUrl() == null) return false;
        if (Arrays.asList(env.getActiveProfiles()).contains("prod")) {
            throw new IllegalStateException("cvp.providers.simulator-url must not be set in production");
        }
        return true;
    }
}
