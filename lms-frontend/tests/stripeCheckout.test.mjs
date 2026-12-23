import test from "node:test";
import assert from "node:assert/strict";
import { usesStripeCheckout } from "../src/utils/stripeCheckout.js";

test("INF02 subscriptions use Stripe for new purchases and existing pending orders", () => {
    for (const title of ["INF.02 — od zera", "INF02", "kurs inf 02", "INF-02"]) {
        const course = { title, billingMode: "SUBSCRIPTION", monthlyPaymentUrl: "https://legacy.example" };
        assert.equal(usesStripeCheckout(course, null, "SUBSCRIPTION"), true);
        assert.equal(usesStripeCheckout(course, { purchaseType: "SUBSCRIPTION" }, "ONE_TIME"), true);
    }
});

test("server payment provider takes precedence and other courses keep their original payment route", () => {
    assert.equal(usesStripeCheckout({ title: "INF.02" }, { paymentProvider: "STRIPE" }), true);
    assert.equal(usesStripeCheckout({ title: "INF.02" }, { paymentProvider: "EXTERNAL", purchaseType: "SUBSCRIPTION" }), false);
    for (const title of ["INF.020", "Java Backend Developer", "INF.03"]) {
        assert.equal(usesStripeCheckout({ title, billingMode: "SUBSCRIPTION" }, null, "SUBSCRIPTION"), false);
    }
    assert.equal(usesStripeCheckout({ title: "INF.02", billingMode: "ONE_TIME" }, null, "ONE_TIME"), false);
});

test("both existing monthly options still use Stripe", () => {
    for (const purchaseType of ["SUBSCRIPTION", "THIRTY_DAYS"]) {
        assert.equal(usesStripeCheckout({ billingMode: "MONTHLY_OPTIONS" }, null, purchaseType), true);
    }
});
