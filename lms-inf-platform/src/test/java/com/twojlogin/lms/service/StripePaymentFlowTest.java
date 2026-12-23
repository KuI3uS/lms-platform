package com.twojlogin.lms.service;

import com.stripe.model.checkout.Session;
import com.stripe.net.ApiResource;
import com.stripe.net.Webhook;
import com.stripe.param.checkout.SessionCreateParams;
import com.twojlogin.lms.config.StripeProperties;
import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.dto.CourseOrderDto;
import com.twojlogin.lms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Wires the actual checkout, signature handler, fulfillment and access service
 * together. Only Stripe's network API and persistence are replaced by fixtures. */
class StripePaymentFlowTest {
    private static final String REF = "EDU-20261201-A1B2C3D4";
    private static final String SID = "cs_test_fixture";
    private static final String SUB = "sub_fixture";
    private static final long END = Instant.parse("2027-01-31T12:00:00Z").getEpochSecond();
    private StripeProperties properties;
    private StripeApi api;
    private CourseOrderRepository orders;
    private CourseEnrollmentRepository enrollments;
    private NotificationService notifications;
    private StripeWebhookEventRepository events;
    private StripeCheckoutService checkout;
    private StripeWebhookService webhook;
    private CourseAccessService access;
    private Authentication auth;
    private CourseOrder order;
    private Course course;
    private User student;
    private AtomicReference<CourseEnrollment> enrollment;
    private Set<String> eventIds;

    @BeforeEach void setup() {
        properties = new StripeProperties();
        properties.setApiKey("sk_test_fixture_not_a_real_key");
        properties.setWebhookSecret("whsec_fixture_not_a_real_secret");
        properties.setFrontendUrl("https://edu-hub.example");
        api = mock(StripeApi.class); orders = mock(CourseOrderRepository.class);
        enrollments = mock(CourseEnrollmentRepository.class); notifications = mock(NotificationService.class);
        events = mock(StripeWebhookEventRepository.class); access = mock(CourseAccessService.class); auth = mock(Authentication.class);
        student = new User(); student.setId(7L); student.setEmail("student@example.test"); student.setRole(Role.STUDENT);
        course = new Course(); course.setId(5L); course.setName("INF.02 — od zera do samodzielnego administratora");
        course.setBillingMode(CourseBillingMode.SUBSCRIPTION); course.setMonthlyPrice(new BigDecimal("29.00"));
        course.setMonthlyPaymentUrl("https://legacy.example/pay");
        order = new CourseOrder(); ReflectionTestUtils.setField(order, "id", 42L);
        order.setUser(student); order.setCourse(course); order.setReference(REF); order.setCurrency("PLN");
        order.setAmount(new BigDecimal("29.00")); order.setOriginalAmount(new BigDecimal("29.00")); order.setDiscountAmount(BigDecimal.ZERO);
        order.setStatus(CourseOrderStatus.PENDING); order.setPurchaseType(CoursePurchaseType.SUBSCRIPTION); order.setStripeCheckoutSessionId(SID);
        when(access.currentUser(auth)).thenReturn(student);
        when(orders.findByIdForUpdate(42L)).thenReturn(Optional.of(order));
        when(orders.findByReferenceForUpdate(REF)).thenReturn(Optional.of(order));
        when(orders.findByReference(REF)).thenReturn(Optional.of(order));
        when(orders.save(any())).thenAnswer(call -> call.getArgument(0));
        when(orders.findFirstByStripeSubscriptionIdOrderByCreatedAtDesc(SUB))
                .thenAnswer(call -> SUB.equals(order.getStripeSubscriptionId()) ? Optional.of(order) : Optional.empty());
        when(orders.findByStripeSubscriptionIdForUpdate(SUB))
                .thenAnswer(call -> SUB.equals(order.getStripeSubscriptionId()) ? List.of(order) : List.of());
        enrollment = new AtomicReference<>();
        when(enrollments.findByUserIdAndCourseId(7L, 5L)).thenAnswer(call -> Optional.ofNullable(enrollment.get()));
        when(enrollments.save(any())).thenAnswer(call -> { enrollment.set(call.getArgument(0)); return enrollment.get(); });
        eventIds = new HashSet<>();
        when(events.existsById(anyString())).thenAnswer(call -> eventIds.contains(call.getArgument(0)));
        when(events.save(any())).thenAnswer(call -> { StripeWebhookEvent event = call.getArgument(0); eventIds.add(event.getEventId()); return event; });
        var orderService = new CourseOrderService(mock(CourseRepository.class), orders, enrollments, mock(UserRepository.class), access, notifications, mock(GamificationService.class));
        var fulfillment = new StripePaymentFulfillment(api, properties, orders, orderService);
        checkout = new StripeCheckoutService(properties, orders, access, api, fulfillment);
        webhook = new StripeWebhookService(properties, events, orderService, fulfillment);
        when(api.retrieve(SID)).thenReturn(paidSession(2900, "pln", REF));
    }

    @Test void inf02SubscriptionUsesStripeAndHidesLegacyPaymentLink() {
        order.setStripeCheckoutSessionId(null);
        CourseOrderDto dto = CourseOrderDto.from(order, true);
        assertEquals("STRIPE", dto.paymentProvider()); assertNull(dto.paymentUrl());
        for (String title : List.of("INF02", "INF 02", "Kurs inf-02", "INF.2")) {
            course.setName(title); assertTrue(CoursePaymentRouting.usesStripe(order), title);
        }
        course.setName("INF.020"); assertFalse(CoursePaymentRouting.usesStripe(order));
        course.setName("Java Backend");
        assertEquals("EXTERNAL", CourseOrderDto.from(order, true).paymentProvider());
        assertEquals("https://legacy.example/pay", CourseOrderDto.from(order, true).paymentUrl());
    }

    @Test void checkoutCreatesCorrectMonthlyPriceAndStableIdempotencyKey() {
        order.setStripeCheckoutSessionId(null);
        Session created = openSession(SID);
        when(api.create(any(), anyString())).thenReturn(created);
        assertEquals(created.getUrl(), checkout.create(42L, auth));
        var params = ArgumentCaptor.forClass(SessionCreateParams.class);
        verify(api).create(params.capture(), eq("eduhub-checkout-" + REF + "-initial"));
        assertEquals(SessionCreateParams.Mode.SUBSCRIPTION, params.getValue().getMode());
        assertEquals(2900L, params.getValue().getLineItems().get(0).getPriceData().getUnitAmount());
        assertEquals(SessionCreateParams.LineItem.PriceData.Recurring.Interval.MONTH, params.getValue().getLineItems().get(0).getPriceData().getRecurring().getInterval());
        assertEquals("student@example.test", params.getValue().getCustomerEmail());
        assertEquals(REF, params.getValue().getClientReferenceId());
        assertEquals(REF, params.getValue().getSubscriptionData().getMetadata().get("order_reference"));
        assertTrue(params.getValue().getExtraParams().get("integration_identifier").toString().matches("eduhub_[a-z]{8}"));
        assertEquals(SID, order.getStripeCheckoutSessionId());
    }

    @Test void lifetimeCheckoutCreatesSinglePaymentWithCorrectDescription() {
        course.setBillingMode(CourseBillingMode.ONE_TIME);
        order.setStripePayment(true);
        order.setPurchaseType(CoursePurchaseType.ONE_TIME);
        order.setStripeCheckoutSessionId(null);
        order.setAmount(new BigDecimal("499.00"));
        when(api.create(any(), anyString())).thenReturn(openSession(SID));
        checkout.create(42L, auth);
        var params = ArgumentCaptor.forClass(SessionCreateParams.class);
        verify(api).create(params.capture(), anyString());
        var price = params.getValue().getLineItems().get(0).getPriceData();
        assertEquals(SessionCreateParams.Mode.PAYMENT, params.getValue().getMode());
        assertEquals(49900L, price.getUnitAmount());
        assertNull(price.getRecurring());
        assertEquals("Dostęp bezterminowy", price.getProductData().getDescription());
        Session session = paidSession(49900, "pln", REF);
        session.setMode("payment");
        when(api.retrieve(SID)).thenReturn(session);
        assertEquals(CourseOrderStatus.PAID, checkout.sync(42L, auth).status());
        assertTrue(enrollment.get().isActive());
        assertNull(enrollment.get().getAccessExpiresAt());
    }

    @Test void thirtyDayCheckoutCreatesSinglePaymentAndExpiresWithoutRenewal() {
        course.setBillingMode(CourseBillingMode.MONTHLY_OPTIONS);
        order.setStripePayment(true);
        order.setPurchaseType(CoursePurchaseType.THIRTY_DAYS);
        order.setStripeCheckoutSessionId(null);
        order.setAmount(new BigDecimal("79.00"));
        when(api.create(any(), anyString())).thenReturn(openSession(SID));
        checkout.create(42L, auth);
        var params = ArgumentCaptor.forClass(SessionCreateParams.class);
        verify(api).create(params.capture(), anyString());
        var price = params.getValue().getLineItems().get(0).getPriceData();
        assertEquals(SessionCreateParams.Mode.PAYMENT, params.getValue().getMode());
        assertEquals(7900L, price.getUnitAmount());
        assertNull(price.getRecurring());
        assertNull(params.getValue().getSubscriptionData());
        Session session = paidSession(7900, "pln", REF);
        session.setMode("payment");
        when(api.retrieve(SID)).thenReturn(session);
        var before = LocalDateTime.now(ZoneId.of("Europe/Warsaw")).plusDays(30).minusSeconds(1);
        assertEquals(CourseOrderStatus.PAID, checkout.sync(42L, auth).status());
        var end = enrollment.get().getAccessExpiresAt();
        assertTrue(end.isAfter(before));
        assertNull(order.getStripeSubscriptionId());
        checkout.sync(42L, auth);
        assertEquals(end, enrollment.get().getAccessExpiresAt());
    }

    @Test void reopeningOpenCheckoutDoesNotCreateAnotherSubscription() {
        when(api.retrieve(SID)).thenReturn(openSession(SID));
        String first = checkout.create(42L, auth);
        assertEquals(first, checkout.create(42L, auth));
        verify(api, never()).create(any(), anyString());
    }

    @Test void onlyExpiredCheckoutAllowsANewSession() {
        Session expired = openSession(SID); expired.setStatus("expired");
        when(api.retrieve(SID)).thenReturn(expired);
        Session next = openSession("cs_test_next"); when(api.create(any(), anyString())).thenReturn(next);
        assertEquals(next.getUrl(), checkout.create(42L, auth));
        verify(api).create(any(), eq("eduhub-checkout-" + REF + "-" + SID));
        assertEquals("cs_test_next", order.getStripeCheckoutSessionId());
    }

    @Test void completedCheckoutIsFulfilledInsteadOfChargingAgain() {
        assertEquals("https://edu-hub.example/checkout/5?payment=success", checkout.create(42L, auth));
        assertPaidUntil(END); verify(api, never()).create(any(), anyString());
    }

    @Test void completedButUnpaidCheckoutIsNotReportedAsSuccessOrChargedAgain() {
        Session session = paidSession(2900, "pln", REF); session.setPaymentStatus("unpaid"); when(api.retrieve(SID)).thenReturn(session);
        assertEquals("https://edu-hub.example/checkout/5?payment=pending", checkout.create(42L, auth));
        assertPending(); verify(api, never()).create(any(), anyString());
    }

    @Test void failedInitialPaymentCanBeRetriedOnItsExistingStripeInvoice() {
        Session session = paidSession(2900, "pln", REF); session.setPaymentStatus("unpaid");
        session.getInvoiceObject().setStatus("open"); session.getInvoiceObject().setHostedInvoiceUrl("https://invoice.stripe.com/i/fixture");
        when(api.retrieve(SID)).thenReturn(session);
        assertEquals("https://invoice.stripe.com/i/fixture", checkout.create(42L, auth));
        assertPending(); verify(api, never()).create(any(), anyString());
    }

    @Test void signedPaymentAutomaticallyMarksOrderPaidAndUnlocksCourse() {
        send("evt_paid", "checkout.session.completed", checkoutEvent("paid"), false);
        assertPaidUntil(END); assertEquals(SUB, order.getStripeSubscriptionId()); assertNotNull(order.getPaidAt());
        assertTrue(eventIds.contains("evt_paid"));
    }

    @Test void duplicateEventsAndBothCompletionNotificationsDoNotExtendAccessTwice() {
        send("evt_paid", "checkout.session.completed", checkoutEvent("paid"), false);
        send("evt_paid", "checkout.session.completed", checkoutEvent("paid"), false);
        send("evt_async", "checkout.session.async_payment_succeeded", checkoutEvent("paid"), false);
        assertPaidUntil(END);
        verify(enrollments, times(1)).save(any());
        verify(notifications, times(1)).create(any(), any(), anyString(), anyString(), anyString());
    }

    @Test void unpaidOrMissingPaymentStatusDoesNotUnlockCourse() {
        send("evt_unpaid", "checkout.session.completed", checkoutEvent("unpaid"), false);
        send("evt_missing", "checkout.session.completed", "{\"id\":\"" + SID + "\"}", false);
        assertPending(); verifyNoInteractions(api);
    }

    @Test void invalidWebhookSignatureDoesNotReadStripeOrChangeOrder() {
        assertThrows(ResponseStatusException.class, () -> webhook.handle("{}", "invalid"));
        assertPending(); verifyNoInteractions(api); assertTrue(eventIds.isEmpty());
    }

    @Test void testAndLiveEventsCannotBeMixed() {
        assertThrows(ResponseStatusException.class, () -> send("evt_live", "checkout.session.completed", checkoutEvent("paid"), true));
        assertPending(); verifyNoInteractions(api); assertTrue(eventIds.isEmpty());
    }

    @Test void retrievedSessionMustMatchConfiguredEnvironment() {
        Session session = paidSession(2900, "pln", REF); session.setLivemode(true); when(api.retrieve(SID)).thenReturn(session);
        rejectPaidEvent();
    }

    @Test void wrongAmountDoesNotGrantAccess() {
        when(api.retrieve(SID)).thenReturn(paidSession(1, "pln", REF)); rejectPaidEvent();
    }

    @Test void wrongCurrencyDoesNotGrantAccess() {
        when(api.retrieve(SID)).thenReturn(paidSession(2900, "usd", REF)); rejectPaidEvent();
    }

    @Test void differentOrderReferenceDoesNotGrantAccess() {
        when(api.retrieve(SID)).thenReturn(paidSession(2900, "pln", "EDU-other")); rejectPaidEvent();
    }

    @Test void conflictingMetadataDoesNotGrantAccess() {
        Session session = paidSession(2900, "pln", REF); session.setMetadata(Map.of("order_reference", "EDU-other"));
        when(api.retrieve(SID)).thenReturn(session); rejectPaidEvent();
    }

    @Test void differentSessionIdDoesNotGrantAccess() {
        Session session = paidSession(2900, "pln", REF); session.setId("cs_test_other"); when(api.retrieve(SID)).thenReturn(session); rejectPaidEvent();
    }

    @Test void incorrectPurchaseModeDoesNotGrantAccess() {
        Session session = paidSession(2900, "pln", REF); session.setMode("payment"); when(api.retrieve(SID)).thenReturn(session); rejectPaidEvent();
    }

    @Test void failedStripeVerificationIsRetriedRatherThanAcknowledgedAsProcessed() {
        Session session = paidSession(2900, "pln", REF); session.setPaymentStatus("unpaid"); when(api.retrieve(SID)).thenReturn(session);
        rejectPaidEvent();
        when(api.retrieve(SID)).thenReturn(paidSession(2900, "pln", REF));
        send("evt_rejected", "checkout.session.completed", checkoutEvent("paid"), false); assertPaidUntil(END);
    }

    @Test void returnToWebsiteCanVerifyPaidSessionWithoutWaitingForWebhook() {
        CourseOrderDto result = checkout.sync(42L, auth);
        assertEquals(CourseOrderStatus.PAID, result.status()); assertPaidUntil(END); assertTrue(eventIds.isEmpty());
    }

    @Test void returnToWebsiteCannotMarkAnUnpaidSessionAsPaid() {
        Session session = openSession(SID); when(api.retrieve(SID)).thenReturn(session);
        assertEquals(CourseOrderStatus.PENDING, checkout.sync(42L, auth).status()); assertPending();
    }

    @Test void syncNeverCreatesCheckoutOrChargesAnOrderWithoutASession() {
        order.setStripeCheckoutSessionId(null);
        assertEquals(CourseOrderStatus.PENDING, checkout.sync(42L, auth).status()); assertPending(); verifyNoInteractions(api);
    }

    @Test void anotherStudentCannotInspectOrStartCheckoutForThisOrder() {
        User other = new User(); other.setId(99L); when(access.currentUser(auth)).thenReturn(other);
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> checkout.sync(42L, auth)).getStatusCode().value());
        assertEquals(403, assertThrows(ResponseStatusException.class, () -> checkout.create(42L, auth)).getStatusCode().value());
        verifyNoInteractions(api); assertPending();
    }

    @Test void administratorCanVerifyStripeAndUnlockThePurchasersAccount() {
        User admin = new User(); admin.setId(99L); when(access.currentUser(auth)).thenReturn(admin); when(access.isAdmin(admin)).thenReturn(true);
        assertEquals(CourseOrderStatus.PAID, checkout.sync(42L, auth).status());
        assertPaidUntil(END); assertEquals(7L, enrollment.get().getUser().getId());
        verify(api, never()).create(any(), anyString());
    }

    @Test void cancelledOrderCannotBeReactivatedByLatePayment() {
        order.setStatus(CourseOrderStatus.CANCELLED);
        assertThrows(ResponseStatusException.class, () -> send("evt_cancelled", "checkout.session.completed", checkoutEvent("paid"), false));
        assertEquals(CourseOrderStatus.CANCELLED, order.getStatus()); assertNull(enrollment.get()); assertTrue(eventIds.isEmpty());
    }

    @Test void renewalsUsePaidInvoicePeriodAndIgnoreDuplicateOrOlderPeriods() {
        send("evt_first", "checkout.session.completed", checkoutEvent("paid"), false);
        long february = Instant.parse("2027-02-28T12:00:00Z").getEpochSecond();
        send("evt_invoice", "invoice.paid", invoiceEvent(february, false), false);
        send("evt_invoice", "invoice.paid", invoiceEvent(february, false), false);
        send("evt_same_period", "invoice.paid", invoiceEvent(february, true), false);
        send("evt_old_period", "invoice.paid", invoiceEvent(END, false), false);
        assertPaidUntil(february);
    }

    @Test void invoiceArrivingBeforeCheckoutEventAlsoUnlocksAccess() {
        send("evt_invoice_first", "invoice.paid", invoiceEvent(END, false), false);
        assertPaidUntil(END); assertEquals(SUB, order.getStripeSubscriptionId());
        send("evt_late_checkout", "checkout.session.completed", checkoutEvent("paid"), false);
        assertPaidUntil(END);
        verify(notifications, times(1)).create(any(), any(), anyString(), anyString(), anyString());
    }

    @Test void failedInvoiceDoesNotExtendAccess() {
        send("evt_first", "checkout.session.completed", checkoutEvent("paid"), false);
        send("evt_failed", "invoice.payment_failed", "{\"subscription\":\"" + SUB + "\"}", false);
        assertPaidUntil(END);
    }

    @Test void cancellingSubscriptionPreservesAlreadyPaidPeriod() {
        send("evt_first", "checkout.session.completed", checkoutEvent("paid"), false);
        send("evt_deleted", "customer.subscription.deleted", "{\"id\":\"" + SUB + "\"}", false);
        assertPaidUntil(END);
    }

    @Test void existingLifetimeAccessIsNeverReplacedWithAnExpiryDate() {
        CourseEnrollment lifetime = new CourseEnrollment(); lifetime.setActive(true); enrollment.set(lifetime);
        send("evt_paid", "checkout.session.completed", checkoutEvent("paid"), false);
        assertEquals(CourseOrderStatus.PAID, order.getStatus()); assertNull(enrollment.get().getAccessExpiresAt());
    }

    @Test void checkoutRequiresWebhookConfigurationBeforeAcceptingPayments() {
        properties.setWebhookSecret("");
        assertEquals(503, assertThrows(ResponseStatusException.class, () -> checkout.create(42L, auth)).getStatusCode().value());
        verifyNoInteractions(api);
    }

    private void rejectPaidEvent() {
        assertThrows(ResponseStatusException.class, () -> send("evt_rejected", "checkout.session.completed", checkoutEvent("paid"), false));
        assertPending(); assertTrue(eventIds.isEmpty());
    }
    private void assertPending() { assertEquals(CourseOrderStatus.PENDING, order.getStatus()); assertNull(enrollment.get()); }
    private void assertPaidUntil(long epoch) {
        assertEquals(CourseOrderStatus.PAID, order.getStatus()); assertNotNull(enrollment.get()); assertTrue(enrollment.get().isActive());
        LocalDateTime end = LocalDateTime.ofInstant(Instant.ofEpochSecond(epoch), ZoneId.of("Europe/Warsaw"));
        assertEquals(end, enrollment.get().getAccessExpiresAt()); assertEquals(end, order.getAccessUntil());
    }
    private void send(String id, String type, String object, boolean live) {
        long timestamp = Instant.now().getEpochSecond();
        String payload = "{\"id\":\"" + id + "\",\"object\":\"event\",\"api_version\":\"2026-08-26.dahlia\",\"livemode\":" + live
                + ",\"type\":\"" + type + "\",\"data\":{\"object\":" + object + "}}";
        try {
            String signature = "t=" + timestamp + ",v1=" + Webhook.Util.computeHmacSha256(properties.getWebhookSecret(), timestamp + "." + payload);
            webhook.handle(payload, signature);
        } catch (java.security.NoSuchAlgorithmException | java.security.InvalidKeyException error) { throw new IllegalStateException(error); }
    }
    private static String checkoutEvent(String paymentStatus) { return "{\"id\":\"" + SID + "\",\"payment_status\":\"" + paymentStatus + "\"}"; }
    private static Session openSession(String id) { Session session = new Session(); session.setId(id); session.setStatus("open"); session.setPaymentStatus("unpaid"); session.setUrl("https://checkout.stripe.com/c/pay/" + id); return session; }
    private static Session paidSession(long total, String currency, String reference) {
        return ApiResource.GSON.fromJson("""
                {"id":"%s","object":"checkout.session","status":"complete","payment_status":"paid","mode":"subscription",
                "amount_total":%d,"currency":"%s","livemode":false,"client_reference_id":"%s","subscription":"%s",
                "metadata":{"order_reference":"%s"},"invoice":{"id":"in_fixture","object":"invoice","status":"paid",
                "lines":{"object":"list","has_more":false,"data":[{"id":"il_fixture","object":"line_item","period":{"start":1,"end":%d}}]}}}
                """.formatted(SID, total, currency, reference, SUB, reference, END), Session.class);
    }
    private static String invoiceEvent(long end, boolean legacy) {
        String parent = legacy ? "\"subscription\":\"" + SUB + "\"," : "\"parent\":{\"subscription_details\":{\"subscription\":\"" + SUB + "\",\"metadata\":{\"order_reference\":\"" + REF + "\"}}},";
        return "{\"id\":\"in_fixture\",\"status\":\"paid\",\"billing_reason\":\"subscription_cycle\",\"total\":2900,\"currency\":\"pln\","
                + parent + "\"lines\":{\"has_more\":false,\"data\":[{\"period\":{\"end\":" + end + "}}]}}";
    }
}
