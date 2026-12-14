package com.twojlogin.lms.service;

import com.twojlogin.lms.repository.ExamAttemptRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Component
public class ClassTestExpiryJob {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ClassTestExpiryJob.class);
    private final ExamAttemptRepository attempts;
    private final ClassTestService service;
    public ClassTestExpiryJob(ExamAttemptRepository attempts, ClassTestService service) { this.attempts = attempts; this.service = service; }
    @Scheduled(fixedDelay = 15_000, initialDelay = 15_000)
    public void closeExpired() {
        for (String id : attempts.findExpiredClassTestIds(LocalDateTime.now(ZoneOffset.UTC))) {
            try { service.closeExpired(id); }
            catch (RuntimeException error) { LOG.warn("Could not finalise timed class test {}: {}", id, error.getClass().getSimpleName()); }
        }
    }
}
