package com.cpq.pricing;

import com.cpq.pricing.PricingModels.ActiveRuleVersion;
import com.cpq.pricing.PricingModels.PricingBreakdown;
import com.cpq.pricing.PricingModels.PricingRequest;
import com.cpq.pricing.PricingModels.PricingRule;
import com.cpq.pricing.PricingModels.TenantSummary;
import com.cpq.tenant.TenantContext;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class PricingController {

    private final TenantRuleService tenantRuleService;

    public PricingController(TenantRuleService tenantRuleService) {
        this.tenantRuleService = tenantRuleService;
    }

    @GetMapping("/tenants")
    public List<TenantSummary> listTenants() {
        return tenantRuleService.listTenants();
    }

    @GetMapping("/rules/active")
    public ActiveRuleVersion getActiveRule() {
        String tenantId = TenantContext.getTenantId()
                .orElseThrow(() -> new IllegalArgumentException("Header X-Tenant-Id is required"));
        return tenantRuleService.getActiveRule(tenantId);
    }

    @PutMapping("/rules")
    @ResponseStatus(HttpStatus.CREATED)
    public ActiveRuleVersion publishRule(@Valid @RequestBody PricingRule rule) {
        String tenantId = TenantContext.getTenantId()
                .orElseThrow(() -> new IllegalArgumentException("Header X-Tenant-Id is required"));
        return tenantRuleService.publishNewRuleVersion(tenantId, rule);
    }

    @PostMapping("/pricing/preview")
    public PricingBreakdown previewPricing(@Valid @RequestBody PricingRequest request) {
        String tenantId = TenantContext.getTenantId()
                .orElseThrow(() -> new IllegalArgumentException("Header X-Tenant-Id is required"));
        return tenantRuleService.preview(tenantId, request);
    }
}
