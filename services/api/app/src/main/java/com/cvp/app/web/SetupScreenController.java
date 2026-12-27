package com.cvp.app.web;

import com.cvp.app.tenancy.TenantRegistry;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Serves the provider setup screen at /setup/?bank=CODE. */
@Controller
public class SetupScreenController {
    private final TenantRegistry tenants;

    public SetupScreenController(TenantRegistry tenants) {
        this.tenants = tenants;
    }

    @GetMapping("/setup/")
    String page() {
        return "forward:/setup/index.html";
    }

    @GetMapping("/setup/sign-in")
    ResponseEntity<Map<String, String>> signIn(@RequestParam String bank) {
        return tenants.issuerForCode(bank)
                .map(i -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("issuer", i, "clientId", "cvp-web")))
                .orElse(ResponseEntity.notFound().build());
    }
}
