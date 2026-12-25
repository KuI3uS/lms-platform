package com.twojlogin.lms.service;

import com.twojlogin.lms.dto.AccessCodeCreateRequest;
import com.twojlogin.lms.entity.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class TrialCampaignsTest {
    @Autowired TrialCampaigns trials;
    @Autowired CourseAccessCodeService codes;
    @Autowired EntityManager em;

    @Test void registrationUsesSharedInventoryOnlyOnce() {
        Course course = new Course();
        course.setName("INF04");
        course.setPublished(true);
        course.setBillingMode(CourseBillingMode.SUBSCRIPTION);
        course.setMonthlyPrice(new BigDecimal("59.99"));
        em.persist(course);
        codes.create(new AccessCodeCreateRequest(course.getId(),AccessCodeType.THIRTY_DAYS,2,14,"KAMPANIA"));
        var code = trials.available("kampania");
        for (int i=0;i<2;i++) {
            User student = new User();
            student.setRole(Role.STUDENT);
            student.setEmail("trial"+i+"@example.org");
            student.setPassword("unusable");
            student.setEnabled(true);
            student.setSignupTrialId(code.getId());
            em.persist(student);
            assertEquals(course.getId(),trials.start(student).courseId());
            assertNull(trials.start(student));
            assertEquals(1,trials.mine(student).size());
        }
        assertEquals(2,code.getUsageCount());
        assertTrue(trials.offers().isEmpty());
        trials.visit("google");
        trials.spend(40000);
        trials.reminders();
        assertFalse(((List<?>)trials.metrics().get("rows")).isEmpty());
    }

    @Test void protectsBudget() {
        assertThrows(ResponseStatusException.class, () -> trials.spend(40001));
    }
}
