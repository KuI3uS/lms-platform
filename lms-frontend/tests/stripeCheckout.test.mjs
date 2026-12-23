import test from "node:test";
import assert from "node:assert/strict";
import { usesStripeCheckout } from "../src/utils/stripeCheckout.js";

test("new orders use Stripe for every paid billing mode", () => {
    for (const billingMode of ["ONE_TIME", "SUBSCRIPTION", "FLEXIBLE", "MONTHLY_OPTIONS"]) {
        assert.equal(usesStripeCheckout({ billingMode }, null), true);
    }
    assert.equal(usesStripeCheckout({ billingMode: "FREE" }, null), false);
    assert.equal(usesStripeCheckout(null, null), false);
});

test("existing orders retain the payment provider returned by the server", () => {
    assert.equal(usesStripeCheckout({ billingMode: "SUBSCRIPTION" }, { paymentProvider: "EXTERNAL" }), false);
    assert.equal(usesStripeCheckout({ billingMode: "ONE_TIME" }, { paymentProvider: "STRIPE" }), true);
});
