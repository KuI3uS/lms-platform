export function usesStripeCheckout(course, order) {
    if (order?.paymentProvider) return order.paymentProvider === "STRIPE";
    return Boolean(course?.billingMode && course.billingMode !== "FREE");
}
