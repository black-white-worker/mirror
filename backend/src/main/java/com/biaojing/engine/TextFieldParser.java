package com.biaojing.engine;

import com.biaojing.domain.entity.LabelField;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文本字段抽取：把粘贴进来的标签文字拆成结构化字段。
 * 这里只用固定正则，不用模型——录入入口的职责是“可解释地拆字段”，
 * 猜错比拆不出更糟，所以置信度一律给 1.0（人工录入天然可信）。
 */
@Component
public class TextFieldParser {

    private static final Pattern NET_CONTENT = Pattern.compile(
            "净含量[:：]?\\s*([0-9.]+)\\s*(kg|千克|g|克|ml|mL|毫升|L|升)");
    private static final Pattern INGREDIENT = Pattern.compile(
            "配料(?:表)?[:：][ \\t]*([^\\n]*)");
    private static final Pattern PRODUCTION_DATE = Pattern.compile(
            "生产日期[:：]?\\s*([0-9]{4}[-/年.][0-9]{1,2}[-/月.][0-9]{1,2})");
    private static final Pattern SHELF_END = Pattern.compile(
            "保质期到期日[:：]?\\s*([0-9]{4}[-/年.][0-9]{1,2}[-/月.][0-9]{1,2})");
    private static final Pattern SHELF_LIFE = Pattern.compile(
            "保质期[:：]?\\s*([0-9]+)\\s*(天|日|个月|月|年)");
    // 致敏提示通常独占一行；不跨行是为了避免把下一行的生产者信息一起吞进来
    private static final Pattern ALLERGEN = Pattern.compile(
            "致敏(?:物质|原)?(?:提示|信息)?[:：]?[ \\t]*([^\\n]*)");
    private static final Pattern EMPHASIS = Pattern.compile(
            "(零添加|不添加|不使用|无添加|特别添加|精选)[^，。;；\\s]{0,12}");

    /** 营养素：key、显示名、默认单位。顺序敏感，饱和脂肪必须排在脂肪之前。 */
    private static final String[][] NUTRIENTS = {
            {"energy", "能量", "kJ"},
            {"protein", "蛋白质", "g"},
            {"saturated_fat", "饱和脂肪", "g"},
            {"fat", "脂肪", "g"},
            {"carbohydrate", "碳水化合物", "g"},
            {"sodium", "钠", "mg"},
            {"sugar", "糖", "g"}
    };

    public List<LabelField> parse(String text) {
        List<LabelField> fields = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return fields;
        }
        String normalized = text.replace('\u3000', ' ');

        matchNumber(fields, NET_CONTENT, normalized, "net_content", "净含量");
        matchText(fields, INGREDIENT, normalized, "ingredient_text", "配料表");
        matchDate(fields, PRODUCTION_DATE, normalized, "production_date", "生产日期");
        matchDate(fields, SHELF_END, normalized, "shelf_life_end", "保质期到期日");
        matchShelfLife(fields, normalized);
        matchText(fields, ALLERGEN, normalized, "allergen_notice", "致敏提示");
        matchNutrients(fields, normalized);
        matchEmphasis(fields, normalized);
        return fields;
    }

    private void matchNumber(List<LabelField> fields, Pattern p, String text, String key, String label) {
        Matcher m = p.matcher(text);
        if (!m.find()) {
            return;
        }
        String value = m.group(1);
        String unit = normalizeUnit(m.group(2));
        fields.add(field(key, label, value + unit, unit, new BigDecimal(value), 1.0));
    }

    private void matchText(List<LabelField> fields, Pattern p, String text, String key, String label) {
        Matcher m = p.matcher(text);
        if (!m.find()) {
            return;
        }
        String value = m.group(1).trim();
        if (!value.isEmpty()) {
            fields.add(field(key, label, value, null, null, 1.0));
        }
    }

    private void matchDate(List<LabelField> fields, Pattern p, String text, String key, String label) {
        Matcher m = p.matcher(text);
        if (!m.find()) {
            return;
        }
        String value = normalizeDate(m.group(1));
        if (value != null) {
            fields.add(field(key, label, value, null, null, 1.0));
        }
    }

    private void matchShelfLife(List<LabelField> fields, String text) {
        Matcher m = SHELF_LIFE.matcher(text);
        if (!m.find()) {
            return;
        }
        int days = switch (m.group(2)) {
            case "个月", "月" -> Integer.parseInt(m.group(1)) * 30;
            case "年" -> Integer.parseInt(m.group(1)) * 365;
            default -> Integer.parseInt(m.group(1));
        };
        fields.add(field("shelf_life_days", "保质期天数", String.valueOf(days), "天",
                new BigDecimal(days), 1.0));
    }

    private void matchNutrients(List<LabelField> fields, String text) {
        Map<String, LabelField> found = new LinkedHashMap<>();
        for (String[] nutrient : NUTRIENTS) {
            String key = nutrient[0];
            String name = nutrient[1];
            if (found.containsKey(key)) {
                continue;
            }
            String regex = ("fat".equals(key) ? "(?<!饱和)" : "") + Pattern.quote(name)
                    + "\\s*[:：]?\\s*([0-9.]+)\\s*(kJ|kcal|千焦|千卡|mg|毫克|g|克)?";
            Matcher m = Pattern.compile(regex).matcher(text);
            if (!m.find()) {
                continue;
            }
            String value = m.group(1);
            String unit = m.group(2) == null ? nutrient[2] : normalizeUnit(m.group(2));
            found.put(key, field(key, name, value, unit, new BigDecimal(value), 1.0));
        }
        fields.addAll(found.values());
    }

    private void matchEmphasis(List<LabelField> fields, String text) {
        Matcher m = EMPHASIS.matcher(text);
        if (!m.find()) {
            return;
        }
        fields.add(field("emphasis_claim", "特别强调用语", m.group(), null, null, 0.95));
    }

    private LabelField field(String key, String label, String value, String unit,
                              BigDecimal numeric, double confidence) {
        LabelField f = new LabelField();
        f.setFieldKey(key);
        f.setFieldLabel(label);
        f.setFieldValue(value);
        f.setUnit(unit);
        f.setNumericValue(numeric);
        f.setConfidence(BigDecimal.valueOf(confidence));
        f.setManualCorrected(0);
        f.setImagePage(0);
        return f;
    }

    private String normalizeUnit(String unit) {
        if (unit == null) {
            return null;
        }
        return switch (unit.toLowerCase()) {
            case "克" -> "g";
            case "千克" -> "kg";
            case "毫克" -> "mg";
            case "毫升" -> "mL";
            case "升" -> "L";
            case "千焦" -> "kJ";
            case "千卡" -> "kcal";
            case "ml" -> "mL";
            case "l" -> "L";
            default -> unit;
        };
    }

    private String normalizeDate(String raw) {
        String cleaned = raw.replaceAll("[年月/.]", "-").replace("日", "");
        String[] parts = cleaned.split("-");
        if (parts.length != 3) {
            return null;
        }
        try {
            return String.format("%04d-%02d-%02d",
                    Integer.parseInt(parts[0]),
                    Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2]));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
