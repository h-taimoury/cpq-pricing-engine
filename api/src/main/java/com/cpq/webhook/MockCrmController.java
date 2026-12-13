package com.cpq.webhook;

import com.cpq.webhook.WebhookModels.MockCrmResponse;
import com.cpq.webhook.WebhookService.MockCrmResult;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal")
public class MockCrmController {

    private final WebhookService webhookService;

    public MockCrmController(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping("/mock-crm")
    public ResponseEntity<MockCrmResponse> receive(
            @RequestHeader(value = "X-Tenant-Id", required = false) String tenantId,
            @RequestHeader(value = HmacSignature.SIGNATURE_HEADER, required = false) String signatureHeader,
            @RequestHeader(value = "X-CPQ-Attempt", defaultValue = "1") int attempt,
            @RequestBody String rawBody
    ) {
        MockCrmResult result = webhookService.handleMockCrmReceipt(tenantId, signatureHeader, attempt, rawBody);
        return ResponseEntity.status(result.httpStatus()).body(result.body());
    }
}
