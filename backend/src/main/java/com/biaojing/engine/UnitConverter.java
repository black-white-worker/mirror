package com.biaojing.engine;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * 量纲归一。比较之前必须先换算到同一基准（质量→g，体积→mL，能量→kJ），
 * 否则“320mg 与 0.32g”会被判成不一致，这是标签核对最常见的假阳性来源。
 */
@Component
public class UnitConverter {

    public static final String MASS = "MASS";
    public static final String VOLUME = "VOLUME";
    public static final String ENERGY = "ENERGY";
    public static final String NONE = "NONE";

    private static final Map<String, BigDecimal> MASS_MAP = new HashMap<>();
    private static final Map<String, BigDecimal> VOLUME_MAP = new HashMap<>();
    private static final Map<String, BigDecimal> ENERGY_MAP = new HashMap<>();

    static {
        MASS_MAP.put("g", BigDecimal.ONE);
        MASS_MAP.put("克", BigDecimal.ONE);
        MASS_MAP.put("kg", new BigDecimal("1000"));
        MASS_MAP.put("千克", new BigDecimal("1000"));
        MASS_MAP.put("mg", new BigDecimal("0.001"));
        MASS_MAP.put("毫克", new BigDecimal("0.001"));
        MASS_MAP.put("ug", new BigDecimal("0.000001"));
        MASS_MAP.put("μg", new BigDecimal("0.000001"));

        VOLUME_MAP.put("ml", BigDecimal.ONE);
        VOLUME_MAP.put("毫升", BigDecimal.ONE);
        VOLUME_MAP.put("l", new BigDecimal("1000"));
        VOLUME_MAP.put("升", new BigDecimal("1000"));

        ENERGY_MAP.put("kj", BigDecimal.ONE);
        ENERGY_MAP.put("千焦", BigDecimal.ONE);
        ENERGY_MAP.put("kcal", new BigDecimal("4.184"));
        ENERGY_MAP.put("千卡", new BigDecimal("4.184"));
        ENERGY_MAP.put("大卡", new BigDecimal("4.184"));
    }

    public record Normalized(BigDecimal value, String dimension) {
    }

    public Normalized normalize(BigDecimal value, String unit) {
        if (value == null) {
            return null;
        }
        if (unit == null || unit.isBlank()) {
            return new Normalized(value, NONE);
        }
        String u = unit.trim().toLowerCase().replaceAll("\\s+", "");
        if (MASS_MAP.containsKey(u)) {
            return new Normalized(value.multiply(MASS_MAP.get(u)), MASS);
        }
        if (VOLUME_MAP.containsKey(u)) {
            return new Normalized(value.multiply(VOLUME_MAP.get(u)), VOLUME);
        }
        if (ENERGY_MAP.containsKey(u)) {
            return new Normalized(value.multiply(ENERGY_MAP.get(u)), ENERGY);
        }
        if ("%".equals(u)) {
            return new Normalized(value, "PERCENT");
        }
        if ("mm".equals(u) || "毫米".equals(u)) {
            return new Normalized(value, "LENGTH");
        }
        return null;
    }

    public BigDecimal toGram(BigDecimal value, String unit) {
        Normalized n = normalize(value, unit);
        return n != null && MASS.equals(n.dimension()) ? n.value() : null;
    }

    public BigDecimal toKj(BigDecimal value, String unit) {
        Normalized n = normalize(value, unit);
        if (n == null) {
            return null;
        }
        return ENERGY.equals(n.dimension()) ? n.value() : null;
    }

    public BigDecimal toMl(BigDecimal value, String unit) {
        Normalized n = normalize(value, unit);
        return n != null && VOLUME.equals(n.dimension()) ? n.value() : null;
    }
}
