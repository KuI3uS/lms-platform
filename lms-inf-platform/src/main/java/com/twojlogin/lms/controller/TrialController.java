package com.twojlogin.lms.controller;

import com.twojlogin.lms.service.*;
import com.twojlogin.lms.dto.AccessCodeRedemptionDto;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/trials")
public class TrialController {
    private final TrialCampaigns trials;
    private final CourseAccessService access;

    public TrialController(TrialCampaigns trials, CourseAccessService access) {
        this.trials=trials;
        this.access=access;
    }

    @GetMapping
    public List<?> offers() { return trials.offers(); }

    @PostMapping("/visit")
    public void visit(@RequestParam(defaultValue="other") String source) { trials.visit(source); }

    @PostMapping("/start")
    public AccessCodeRedemptionDto start(Authentication auth) { return trials.start(access.currentUser(auth)); }

    @GetMapping("/mine")
    public List<?> mine(Authentication auth) { return trials.mine(access.currentUser(auth)); }

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/metrics")
    public Map<String,Object> metrics() { return trials.metrics(); }

    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/spend")
    public void spend(@RequestParam int cents) { trials.spend(cents); }
}
