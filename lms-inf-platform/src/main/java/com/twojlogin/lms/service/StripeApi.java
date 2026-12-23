package com.twojlogin.lms.service;

import com.stripe.StripeClient;
import com.stripe.exception.StripeException;
import com.stripe.model.checkout.Session;
import com.stripe.net.RequestOptions;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionRetrieveParams;
import com.twojlogin.lms.config.StripeProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class StripeApi {
    private static final Logger LOG = LoggerFactory.getLogger(StripeApi.class);
    private final StripeProperties properties;

    public StripeApi(StripeProperties properties) { this.properties = properties; }

    private StripeClient client() {
        if (!properties.checkoutConfigured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Płatności Stripe nie są skonfigurowane");
        return StripeClient.builder().setApiKey(properties.getApiKey())
                .setConnectTimeout(5000).setReadTimeout(10000).setMaxNetworkRetries(1).build();
    }

    public Session create(SessionCreateParams params, String idempotencyKey) {
        try {
            return client().v1().checkout().sessions().create(params,
                    RequestOptions.builder().setIdempotencyKey(idempotencyKey).build());
        } catch (StripeException error) { throw unavailable(error); }
    }

    public Session retrieve(String sessionId) {
        try {
            return client().v1().checkout().sessions().retrieve(sessionId,
                    SessionRetrieveParams.builder().addExpand("invoice").build());
        } catch (StripeException error) { throw unavailable(error); }
    }

    private ResponseStatusException unavailable(StripeException error) {
        // Do not log SDK exception messages, response bodies or credentials.
        LOG.warn("Stripe API failed: type={}, status={}, requestId={}", error.getClass().getSimpleName(), error.getStatusCode(), error.getRequestId());
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                "Nie udało się połączyć ze Stripe. Spróbuj ponownie; jeśli problem się powtarza, skontaktuj się z pomocą.");
    }
}
