package com.twojlogin.lms.controller;

import com.twojlogin.lms.dto.QuestionImportDto.*;
import com.twojlogin.lms.service.QuestionImportService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/questions/module/{moduleId}/import")
@PreAuthorize("hasRole('ADMIN')")
public class QuestionImportController {
    private final QuestionImportService service;
    public QuestionImportController(QuestionImportService service) { this.service = service; }
    @GetMapping("/settings")
    public Settings settings(@PathVariable Long moduleId) { return service.settings(moduleId); }
    @PutMapping("/settings")
    public Settings updateSettings(@PathVariable Long moduleId, @RequestBody UpdateSettings request) {
        return service.updateSettings(moduleId, request);
    }
    @PutMapping("/availability")
    public Settings availability(@PathVariable Long moduleId, @RequestBody Availability request) { return service.availability(moduleId, request); }
    @PostMapping("/preview")
    public Preview preview(@PathVariable Long moduleId, @RequestBody Request request) { return service.preview(moduleId, request); }
    @PostMapping
    public Result save(@PathVariable Long moduleId, @RequestBody Request request) { return service.save(moduleId, request); }
}
