package com.cpq.webhook;

import com.cpq.tenant.TenantContext;
import com.cpq.webhook.WebhookModels.TenantWebhookConfig;
import com.cpq.webhook.WebhookModels.UpdateWebhookModeRequest;
import com.cpq.webhook.WebhookModels.WebhookDeliveryRecord;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class WebhookController {

    private final WebhookService webhookService;

    public WebhookController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @GetMapping("/webhooks/deliveries")
    public List<WebhookDeliveryRecord> listDeliveries(
            @RequestParam(name = "quote_id", required = false) UUID quoteId,
            @RequestParam(name = "limit", defaultValue = "50") int limit
    ) {
        return webhookService.listDeliveries(requireTenant(), quoteId, limit);
    }

    @GetMapping("/webhooks/deliveries/{deliveryId}")
    public WebhookDeliveryRecord getDelivery(@PathVariable UUID deliveryId) {
        return webhookService.getDelivery(requireTenant(), deliveryId);
    }

    @PostMapping("/webhooks/deliveries/{deliveryId}/replay")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public WebhookDeliveryRecord replayDelivery(@PathVariable UUID deliveryId) {
        return webhookService.replayDelivery(requireTenant(), deliveryId);
    }

    @PatchMapping("/tenants/webhook-mode")
    public TenantWebhookConfig updateWebhookMode(@Valid @RequestBody UpdateWebhookModeRequest request) {
        return webhookService.updateTenantWebhookMode(requireTenant(), request);
    }

    private static String requireTenant() {
        return TenantContext.getTenantId()
                .orElseThrow(() -> new IllegalArgumentException("Header X-Tenant-Id is required"));
    }
}
