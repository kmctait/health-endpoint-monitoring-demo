package com.example.healthdemo.web;

import com.example.healthdemo.demo.DemoScenario;
import com.example.healthdemo.demo.DemoScenarioInfo;
import com.example.healthdemo.demo.DemoScenarioResult;
import com.example.healthdemo.demo.DemoService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;

/** Runs the end-to-end demonstrations surfaced on the dashboard. */
@RestController
@RequestMapping("/api/demo/scenarios")
public class DemoController {

    private final DemoService demo;

    public DemoController(DemoService demo) {
        this.demo = demo;
    }

    @GetMapping
    public List<DemoScenarioInfo> scenarios() {
        return Arrays.stream(DemoScenario.values()).map(DemoScenarioInfo::from).toList();
    }

    @PostMapping("/{id}")
    public DemoScenarioResult run(@PathVariable String id) {
        return demo.run(DemoScenario.fromId(id));
    }
}
