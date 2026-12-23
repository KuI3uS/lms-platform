import { getCourseQualification } from "./courseDirections.js";

export function usesStripeCheckout(course, order, purchaseType) {
    if (order?.paymentProvider) return order.paymentProvider === "STRIPE";
    // Keep working during deployment while an older API does not expose the provider.
    return course?.billingMode === "MONTHLY_OPTIONS"
        || ((order?.purchaseType || purchaseType) === "SUBSCRIPTION" && getCourseQualification(course) === "INF.02");
}
