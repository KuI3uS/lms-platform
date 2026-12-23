package com.twojlogin.lms.service;

import com.stripe.model.checkout.Session;
import com.stripe.param.checkout.SessionCreateParams;
import com.twojlogin.lms.config.StripeProperties;
import com.twojlogin.lms.entity.CourseOrder;
import com.twojlogin.lms.entity.CourseOrderStatus;
import com.twojlogin.lms.entity.CoursePaymentRouting;
import com.twojlogin.lms.entity.CoursePurchaseType;
import com.twojlogin.lms.entity.User;
import com.twojlogin.lms.dto.CourseOrderDto;
import com.twojlogin.lms.repository.CourseOrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.RoundingMode;
import java.util.Locale;

@Service
public class StripeCheckoutService {
    private final StripeProperties properties;
    private final CourseOrderRepository orderRepository;
    private final CourseAccessService accessService;
    private final StripeApi api;
    private final StripePaymentFulfillment fulfillment;

    public StripeCheckoutService(
            StripeProperties properties,
            CourseOrderRepository orderRepository,
            CourseAccessService accessService,
            StripeApi api,
            StripePaymentFulfillment fulfillment
    ) {
        this.properties = properties;
        this.orderRepository = orderRepository;
        this.accessService = accessService;
        this.api = api;
        this.fulfillment = fulfillment;
    }

    @Transactional
    public String create(Long orderId, Authentication authentication) {
        if (!properties.checkoutConfigured() || !properties.webhookConfigured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Płatności Stripe nie są jeszcze skonfigurowane");
        }
        User user = accessService.currentUser(authentication);
        CourseOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Nie znaleziono zamówienia"));
        if (!order.getUser().getId().equals(user.getId()) && !accessService.isAdmin(user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (order.getStatus() != CourseOrderStatus.PENDING || order.getAmount().signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Zamówienie nie oczekuje na płatność");
        }

        if (!CoursePaymentRouting.usesStripe(order)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "To zamówienie korzysta z wcześniejszej metody płatności");
        }
        String baseUrl = properties.getFrontendUrl().replaceAll("/+$", "");
        String previousSession = order.getStripeCheckoutSessionId();
        if (previousSession != null) {
            Session existing = api.retrieve(previousSession);
            if ("complete".equals(existing.getStatus())) {
                boolean paid = fulfillment.complete(existing);
                if (!paid && existing.getInvoiceObject() != null && existing.getInvoiceObject().getHostedInvoiceUrl() != null) {
                    return existing.getInvoiceObject().getHostedInvoiceUrl();
                }
                return baseUrl + "/checkout/" + order.getCourse().getId() + "?payment=" + (paid ? "success" : "pending");
            }
            if ("open".equals(existing.getStatus()) && existing.getUrl() != null) return existing.getUrl();
            if (!"expired".equals(existing.getStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Płatność jest już przetwarzana. Sprawdź status zamówienia.");
            }
        }

        boolean recurring = order.getPurchaseType() == CoursePurchaseType.SUBSCRIPTION;
        SessionCreateParams.LineItem.PriceData.Builder price = SessionCreateParams.LineItem.PriceData.builder()
                .setCurrency(order.getCurrency().toLowerCase(Locale.ROOT))
                .setUnitAmount(order.getAmount().movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact())
                .setProductData(SessionCreateParams.LineItem.PriceData.ProductData.builder()
                        .setName(courseTitle(order))
                        .setDescription(switch (order.getPurchaseType()) {
                            case SUBSCRIPTION -> "Abonament odnawiany co miesiąc";
                            case THIRTY_DAYS -> "Dostęp przez 30 dni bez odnowienia";
                            case ONE_TIME -> "Dostęp bezterminowy";
                        })
                        .build());
        if (recurring) {
            price.setRecurring(SessionCreateParams.LineItem.PriceData.Recurring.builder()
                    .setInterval(SessionCreateParams.LineItem.PriceData.Recurring.Interval.MONTH)
                    .build());
        }

        SessionCreateParams.Builder builder = SessionCreateParams.builder()
                .setMode(recurring ? SessionCreateParams.Mode.SUBSCRIPTION : SessionCreateParams.Mode.PAYMENT)
                .setSuccessUrl(baseUrl + "/checkout/" + order.getCourse().getId() + "?payment=success")
                .setCancelUrl(baseUrl + "/checkout/" + order.getCourse().getId() + "?payment=cancelled")
                .setCustomerEmail(order.getUser().getEmail())
                .setClientReferenceId(order.getReference())
                .putMetadata("order_reference", order.getReference())
                .putMetadata("integration", "eduhub_course_checkout")
                .putExtraParam("integration_identifier", integrationIdentifier(order.getReference()))
                .addLineItem(SessionCreateParams.LineItem.builder()
                        .setQuantity(1L)
                        .setPriceData(price.build())
                        .build());
        if (recurring) builder.setSubscriptionData(SessionCreateParams.SubscriptionData.builder()
                .putMetadata("order_reference", order.getReference()).build());
        SessionCreateParams params = builder.build();

        // A retry after a network error must reuse the same Stripe operation.
        Session session = api.create(params, "eduhub-checkout-" + order.getReference() + "-" + (previousSession == null ? "initial" : previousSession));
        order.setStripeCheckoutSessionId(session.getId());
        orderRepository.save(order);
        return session.getUrl();
    }

    @Transactional
    public CourseOrderDto sync(Long orderId, Authentication authentication) {
        User user = accessService.currentUser(authentication);
        CourseOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Nie znaleziono zamówienia"));
        if (!order.getUser().getId().equals(user.getId()) && !accessService.isAdmin(user)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (order.getStatus() == CourseOrderStatus.PENDING && order.getStripeCheckoutSessionId() != null) {
            fulfillment.completeCheckout(order.getStripeCheckoutSessionId());
        }
        return CourseOrderDto.from(order, order.getStatus() == CourseOrderStatus.PENDING);
    }

    private String courseTitle(CourseOrder order) {
        return order.getCourse().getTitle() == null
                ? order.getCourse().getName()
                : order.getCourse().getTitle();
    }

    private String integrationIdentifier(String reference) {
        String suffix = reference.substring(Math.max(0, reference.length() - 8)).toLowerCase(Locale.ROOT);
        StringBuilder letters = new StringBuilder();
        for (char value : suffix.toCharArray()) letters.append(value >= '0' && value <= '9' ? (char) ('k' + value - '0') : value >= 'a' && value <= 'z' ? value : 'x');
        while (letters.length() < 8) letters.append('x');
        return "eduhub_" + letters;
    }
}
