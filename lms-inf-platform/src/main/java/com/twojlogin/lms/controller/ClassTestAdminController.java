package com.twojlogin.lms.controller;

import com.twojlogin.lms.dto.ClassTestAdminDto.*;
import com.twojlogin.lms.service.ClassTestService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/class-tests/{moduleId}")
@PreAuthorize("hasRole('ADMIN')")
public class ClassTestAdminController {
    @ModelAttribute
    public void preventCaching(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }
    private final ClassTestService service;
    public ClassTestAdminController(ClassTestService service) { this.service = service; }
    @GetMapping("/attempts")
    public Page attempts(@PathVariable Long moduleId, @RequestParam(defaultValue = "0") int page,
                         Authentication authentication) {
        return service.adminAttempts(moduleId, page, authentication);
    }
    @PostMapping("/attempts/{publicId}/reset")
    public ResetResult reset(@PathVariable Long moduleId, @PathVariable String publicId,
                             @RequestBody ResetRequest request, Authentication authentication) {
        return service.adminReset(moduleId, publicId, request, authentication);
    }
    @GetMapping("/reset-all")
    public ResetAllPreview previewResetAll(@PathVariable Long moduleId, Authentication authentication) {
        return service.previewResetAll(moduleId, authentication);
    }
    @PostMapping("/reset-all")
    public ResetAllResult resetAll(@PathVariable Long moduleId, @RequestBody ResetAllRequest request,
                                   Authentication authentication) {
        return service.adminResetAll(moduleId, request, authentication);
    }
    @GetMapping("/review")
    public ReviewSettings review(@PathVariable Long moduleId, Authentication authentication) {
        return service.reviewSettings(moduleId, authentication);
    }
    @PutMapping("/review")
    public ReviewSettings review(@PathVariable Long moduleId, @RequestBody ReviewRequest request, Authentication authentication) {
        return service.publishReview(moduleId, request, authentication);
    }
    @DeleteMapping("/questions")
    public ClearResult clear(@PathVariable Long moduleId, @RequestBody ClearRequest request, Authentication authentication) {
        return service.clearPool(moduleId, request, authentication);
    }
}
