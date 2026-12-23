package com.twojlogin.lms.service;

import com.stripe.model.Invoice;
import com.stripe.model.checkout.Session;
import com.twojlogin.lms.config.StripeProperties;
import com.twojlogin.lms.entity.CourseOrder;
import com.twojlogin.lms.entity.CourseOrderStatus;
import com.twojlogin.lms.repository.CourseOrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Objects;

@Service
public class StripePaymentFulfillment {
    private static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    private final StripeApi api;
    private final StripeProperties properties;
    private final CourseOrderRepository orders;
    private final CourseOrderService orderService;

    public StripePaymentFulfillment(StripeApi api, StripeProperties properties, CourseOrderRepository orders, CourseOrderService orderService) {
        this.api = api; this.properties = properties; this.orders = orders; this.orderService = orderService;
    }

    public boolean completeCheckout(String sessionId) { return complete(api.retrieve(sessionId)); }

    public boolean complete(Session session) {
        if (!"paid".equals(session.getPaymentStatus()) || !"complete".equals(session.getStatus())) return false;
        if (!Objects.equals(session.getLivemode(), properties.liveMode())) throw mismatch();
        String reference = session.getClientReferenceId();
        if (reference == null || reference.isBlank() || session.getAmountTotal() == null || session.getCurrency() == null) throw mismatch();
        String metadataReference = session.getMetadata() == null ? null : session.getMetadata().get("order_reference");
        if (metadataReference != null && !reference.equals(metadataReference)) throw mismatch();
        boolean recurring = "subscription".equals(session.getMode());
        if (!recurring && !"payment".equals(session.getMode())) throw mismatch();
        LocalDateTime periodEnd = null;
        if (recurring) {
            Invoice invoice = session.getInvoiceObject();
            if (session.getSubscription() == null || invoice == null || !"paid".equals(invoice.getStatus())
                    || invoice.getLines() == null || Boolean.TRUE.equals(invoice.getLines().getHasMore())) throw mismatch();
            Long end = invoice.getLines().getData().stream().filter(line -> line.getPeriod() != null)
                    .map(line -> line.getPeriod().getEnd()).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
            if (end == null || end <= 0) throw mismatch();
            periodEnd = fromEpoch(end);
        }
        orderService.confirmStripePayment(reference, session.getId(), recurring ? session.getSubscription() : null,
                BigDecimal.valueOf(session.getAmountTotal(), 2), session.getCurrency(), periodEnd);
        return true;
    }

    public void invoicePaid(JsonNode invoice) {
        String reason = invoice.path("billing_reason").asText("");
        if (!"paid".equals(invoice.path("status").asText())
                || !("subscription_cycle".equals(reason) || "subscription_create".equals(reason))) return;
        String subscriptionId = subscriptionId(invoice);
        if (subscriptionId == null) return;
        CourseOrder order = orders.findFirstByStripeSubscriptionIdOrderByCreatedAtDesc(subscriptionId).orElse(null);
        if (order == null) {
            String reference = invoice.path("parent").path("subscription_details").path("metadata").path("order_reference").asText("");
            if (reference.isBlank()) reference = invoice.path("subscription_details").path("metadata").path("order_reference").asText("");
            if (!reference.isBlank()) order = orders.findByReference(reference).orElse(null);
        }
        // Ignore invoices belonging to other products on the same Stripe account.
        if (order == null) return;
        if (order.getStatus() == CourseOrderStatus.PENDING) {
            if (order.getStripeCheckoutSessionId() == null || !completeCheckout(order.getStripeCheckoutSessionId())) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Oczekiwanie na potwierdzenie płatności Stripe");
            }
        }
        if (Boolean.TRUE.equals(invoice.path("lines").path("has_more").asBoolean(false))) throw mismatch();
        long periodEnd = 0;
        for (JsonNode line : invoice.path("lines").path("data")) periodEnd = Math.max(periodEnd, line.path("period").path("end").asLong(0));
        if (periodEnd <= 0 || !invoice.path("total").isIntegralNumber() || invoice.path("currency").asText("").isBlank()) throw mismatch();
        orderService.renewStripeSubscription(subscriptionId, fromEpoch(periodEnd), BigDecimal.valueOf(invoice.path("total").asLong(), 2), invoice.path("currency").asText());
    }

    static String subscriptionId(JsonNode invoice) {
        JsonNode node = invoice.path("subscription");
        if (node.isMissingNode() || node.isNull()) node = invoice.path("parent").path("subscription_details").path("subscription");
        String id = node.isObject() ? node.path("id").asText("") : node.asText("");
        return id.isBlank() ? null : id;
    }

    private static LocalDateTime fromEpoch(long seconds) { return LocalDateTime.ofInstant(Instant.ofEpochSecond(seconds), WARSAW); }
    private static ResponseStatusException mismatch() { return new ResponseStatusException(HttpStatus.CONFLICT, "Niezgodne dane płatności Stripe"); }
}
