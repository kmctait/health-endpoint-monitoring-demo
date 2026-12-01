package com.example.healthdemo.web;

import com.example.healthdemo.core.DependencyView;
import com.example.healthdemo.core.HealthOverview;
import com.example.healthdemo.health.HealthOverviewService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Read-only API used by the dashboard. */
@RestController
@RequestMapping("/api/health")
public class HealthOverviewController {

    private final HealthOverviewService overviewService;

    public HealthOverviewController(HealthOverviewService overviewService) {
        this.overviewService = overviewService;
    }

    @GetMapping("/overview")
    public HealthOverview overview() {
        return overviewService.overview();
    }

    @GetMapping("/dependencies")
    public List<DependencyView> dependencies() {
        return overviewService.overview().dependencies();
    }
}
