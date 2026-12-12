package com.biaojing.engine;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class StrategyRegistry {

    private final Map<String, StrategyHandler> handlers = new HashMap<>();

    public StrategyRegistry(List<StrategyHandler> handlerList) {
        for (StrategyHandler h : handlerList) {
            handlers.put(h.name().toUpperCase(), h);
        }
    }

    public StrategyHandler get(String name) {
        return name == null ? null : handlers.get(name.toUpperCase());
    }
}
