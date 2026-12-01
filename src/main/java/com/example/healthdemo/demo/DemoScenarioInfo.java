package com.example.healthdemo.demo;

public record DemoScenarioInfo(String id, String label, String description) {

    public static DemoScenarioInfo from(DemoScenario scenario) {
        return new DemoScenarioInfo(scenario.id(), scenario.label(), scenario.description());
    }
}
