package com.twojlogin.lms.service;

import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.net.Webhook;
import com.twojlogin.lms.config.StripeProperties;
import com.twojlogin.lms.entity.StripeWebhookEvent;
import com.twojlogin.lms.repository.StripeWebhookEventRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class StripeWebhookService {
    private static final ObjectMapper JSON = JsonMapper.builder().build();
    private static final Logger LOG = LoggerFactory.getLogger(StripeWebhookService.class);
    private final StripeProperties properties;
    private final StripeWebhookEventRepository eventRepository;
    private final CourseOrderService orderService;
    private final StripePaymentFulfillment fulfillment;

    public StripeWebhookService(
            StripeProperties properties,
            StripeWebhookEventRepository eventRepository,
            CourseOrderService orderService,
            StripePaymentFulfillment fulfillment
    ) {
        this.properties = properties;
        this.eventRepository = eventRepository;
        this.orderService = orderService;
        this.fulfillment = fulfillment;
    }

    @Transactional
    public void handle(String payload, String signature) {
        if (!properties.webhookConfigured() || !properties.checkoutConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Webhook Stripe nie jest skonfigurowany");
        }
        final Event verified;
        try {
            verified = Webhook.constructEvent(payload, signature, properties.getWebhookSecret());
        } catch (SignatureVerificationException | RuntimeException exception) {
            LOG.warn("Rejected Stripe webhook signature");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Nieprawidłowy podpis Stripe");
        }
        if (!Objects.equals(verified.getLivemode(), properties.liveMode())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Niezgodne środowisko Stripe");
        }
        if (eventRepository.existsById(verified.getId())) return;

        JsonNode root = JSON.readTree(payload);
        JsonNode object = root.path("data").path("object");
        switch (verified.getType()) {
            case "checkout.session.completed", "checkout.session.async_payment_succeeded" -> {
                if ("paid".equals(object.path("payment_status").asText(""))) {
                    String sessionId = object.path("id").asText("");
                    if (sessionId.isBlank() || !fulfillment.completeCheckout(sessionId)) {
                        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Oczekiwanie na potwierdzenie płatności Stripe");
                    }
                }
            }
            case "invoice.paid" -> {
                fulfillment.invoicePaid(object);
            }
            case "invoice.payment_failed" -> {
                String subscriptionId = subscriptionId(object);
                if (subscriptionId != null) orderService.notifyStripePaymentFailed(subscriptionId);
            }
            case "customer.subscription.deleted" -> {
                String subscriptionId = nullableText(object.path("id"));
                if (subscriptionId != null) orderService.cancelStripeSubscription(subscriptionId);
            }
            default -> { }
        }

        StripeWebhookEvent processed = new StripeWebhookEvent();
        processed.setEventId(verified.getId());
        processed.setEventType(verified.getType());
        processed.setProcessedAt(LocalDateTime.now());
        eventRepository.save(processed);
        LOG.info("Stripe event processed: id={}, type={}", verified.getId(), verified.getType());
    }

    private String subscriptionId(JsonNode invoice) {
        return StripePaymentFulfillment.subscriptionId(invoice);
    }

    private String nullableText(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        String value = node.asText("").trim();
        return value.isBlank() ? null : value;
    }
}
