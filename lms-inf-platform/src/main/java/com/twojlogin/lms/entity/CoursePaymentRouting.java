package com.twojlogin.lms.entity;

import java.util.regex.Pattern;

public final class CoursePaymentRouting {
    private static final Pattern INF02 = Pattern.compile("(?iu)(?:^|[^\\p{L}\\p{N}])inf[\\s._-]*0?2(?=$|[^\\p{L}\\p{N}])");
    private CoursePaymentRouting() { }

    public static boolean usesStripe(CourseOrder order) {
        if (order.getStripeCheckoutSessionId() != null) return true;
        if (order.getStripePayment() != null) return order.getStripePayment();
        Course course = order.getCourse();
        if (course.getBillingMode() == CourseBillingMode.MONTHLY_OPTIONS) return true;
        String title = (course.getTitle() == null ? "" : course.getTitle()) + " " + (course.getName() == null ? "" : course.getName());
        return order.getPurchaseType() == CoursePurchaseType.SUBSCRIPTION && INF02.matcher(title).find();
    }
}
