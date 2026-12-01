package com.example.healthdemo.web;

import com.example.healthdemo.monitor.MonitorSnapshot;
import com.example.healthdemo.monitor.MonitoringAgent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only view of what the simulated monitoring agent has observed. */
@RestController
@RequestMapping("/api/monitor")
public class MonitorController {

    private final MonitoringAgent monitor;

    public MonitorController(MonitoringAgent monitor) {
        this.monitor = monitor;
    }

    @GetMapping
    public MonitorSnapshot snapshot() {
        return monitor.snapshot();
    }
}
