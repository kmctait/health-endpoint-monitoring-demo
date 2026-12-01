package com.example.healthdemo.demo;

import java.util.Map;

public record DemoScenarioResult(
        String scenario,
        String label,
        String verdict,
        Map<String, Object> observations) {
}
