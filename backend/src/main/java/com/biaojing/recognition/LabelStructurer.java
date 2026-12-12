package com.biaojing.recognition;

import com.biaojing.domain.entity.LabelField;
import com.biaojing.engine.TextFieldParser;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 结构化层：把 OCR 文字块按“关键词 + 位置”归到字段，并给每个字段附上证据框。
 *
 * <p>为什么不用大模型直接判字段：这里要的是可解释、可复现。先用固定规则分行、
 * 再复用 TextFieldParser 的归一化逻辑（日期、保质期、单位），
 * 抽不出来就留空，交给“信息不足”，绝不猜。</p>
 */
@Component
public class LabelStructurer {

    /** 字段 → 关键词。顺序影响同义词优先级，饱和脂肪必须排在脂肪之前 */
    private static final Map<String, List<String>> KEYWORDS = new LinkedHashMap<>();

    static {
        KEYWORDS.put("net_content", List.of("净含量"));
        KEYWORDS.put("ingredient_text", List.of("配料"));
        KEYWORDS.put("production_date", List.of("生产日期"));
        KEYWORDS.put("shelf_life_end", List.of("保质期到期日", "到期日"));
        KEYWORDS.put("shelf_life_days", List.of("保质期"));
        KEYWORDS.put("allergen_notice", List.of("致敏"));
        KEYWORDS.put("energy", List.of("能量"));
        KEYWORDS.put("protein", List.of("蛋白质"));
        KEYWORDS.put("saturated_fat", List.of("饱和脂肪"));
        KEYWORDS.put("fat", List.of("脂肪"));
        KEYWORDS.put("carbohydrate", List.of("碳水化合物"));
        KEYWORDS.put("sodium", List.of("钠"));
        KEYWORDS.put("sugar", List.of("糖"));
    }

    private final TextFieldParser parser = new TextFieldParser();

    public List<StructuredField> structure(List<OcrWord> words) {
        if (words == null || words.isEmpty()) {
            return List.of();
        }
        List<Line> lines = lines(words);
        String fullText = lines.stream().map(Line::text).reduce((a, b) -> a + "\n" + b).orElse("");
        List<LabelField> parsed = parser.parse(fullText);

        List<StructuredField> out = new ArrayList<>();
        for (LabelField f : parsed) {
            if (f.getFieldValue() == null || f.getFieldValue().isBlank()) {
                continue;
            }
            Line line = bestLine(f, lines);
            List<ImageTransform.Point> polygon = line == null ? List.of() : line.polygon();
            double confidence = line == null ? f.getConfidence().doubleValue() : line.confidence();
            out.add(new StructuredField(f.getFieldKey(), f.getFieldLabel(),
                    line == null ? f.getFieldValue() : line.text(),
                    f.getFieldValue(), f.getUnit(), f.getNumericValue(), confidence, polygon));
        }
        return out;
    }

    /**
     * 行聚类：按 y 中心排序，垂直重叠超过一半即视为同一行。
     * 标签常有多栏（生产日期与保质期并排），聚成一行不影响字段抽取，反而让证据框更完整。
     */
    List<Line> lines(List<OcrWord> words) {
        List<OcrWord> sorted = new ArrayList<>(words);
        sorted.sort(Comparator.comparingDouble(w -> centerY(w.polygon())));
        List<List<OcrWord>> groups = new ArrayList<>();
        for (OcrWord w : sorted) {
            double cy = centerY(w.polygon());
            double h = height(w.polygon());
            boolean placed = false;
            for (List<OcrWord> group : groups) {
                double gcy = group.stream().mapToDouble(x -> centerY(x.polygon())).average().orElse(0);
                double gh = group.stream().mapToDouble(x -> height(x.polygon())).max().orElse(1);
                if (Math.abs(cy - gcy) <= Math.max(h, gh) * 0.5) {
                    group.add(w);
                    placed = true;
                    break;
                }
            }
            if (!placed) {
                List<OcrWord> group = new ArrayList<>();
                group.add(w);
                groups.add(group);
            }
        }

        List<Line> lines = new ArrayList<>();
        for (List<OcrWord> group : groups) {
            group.sort(Comparator.comparingDouble(w -> minX(w.polygon())));
            String text = group.stream().map(OcrWord::text).reduce("", (a, b) -> a + b);
            double confidence = group.stream().mapToDouble(OcrWord::confidence).min().orElse(0.5);
            lines.add(new Line(text, confidence, box(group)));
        }
        lines.sort(Comparator.comparingDouble(l -> l.polygon().get(0).y()));
        return lines;
    }

    private Line bestLine(LabelField field, List<Line> lines) {
        List<String> keywords = KEYWORDS.get(field.getFieldKey());
        if (keywords == null) {
            if ("emphasis_claim".equals(field.getFieldKey())) {
                return lines.stream()
                        .filter(l -> l.text().contains(field.getFieldValue()))
                        .findFirst()
                        .orElseGet(() -> lines.stream()
                                .filter(l -> l.text().contains("零添加") || l.text().contains("不添加"))
                                .findFirst().orElse(null));
            }
            return null;
        }
        for (String keyword : keywords) {
            for (Line line : lines) {
                if (!line.text().contains(keyword)) {
                    continue;
                }
                if ("fat".equals(field.getFieldKey()) && line.text().contains("饱和脂肪")) {
                    continue;
                }
                if ("sugar".equals(field.getFieldKey()) && line.text().contains("碳水化合物")) {
                    continue;
                }
                return line;
            }
        }
        return null;
    }

    private List<ImageTransform.Point> box(List<OcrWord> group) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (OcrWord w : group) {
            for (ImageTransform.Point p : w.polygon()) {
                minX = Math.min(minX, p.x());
                minY = Math.min(minY, p.y());
                maxX = Math.max(maxX, p.x());
                maxY = Math.max(maxY, p.y());
            }
        }
        return List.of(new ImageTransform.Point(minX, minY),
                new ImageTransform.Point(maxX, minY),
                new ImageTransform.Point(maxX, maxY),
                new ImageTransform.Point(minX, maxY));
    }

    private static double centerY(List<ImageTransform.Point> polygon) {
        return (minY(polygon) + maxY(polygon)) / 2.0;
    }

    private static double height(List<ImageTransform.Point> polygon) {
        return Math.max(1, maxY(polygon) - minY(polygon));
    }

    private static double minX(List<ImageTransform.Point> polygon) {
        return polygon.stream().mapToDouble(ImageTransform.Point::x).min().orElse(0);
    }

    private static double minY(List<ImageTransform.Point> polygon) {
        return polygon.stream().mapToDouble(ImageTransform.Point::y).min().orElse(0);
    }

    private static double maxY(List<ImageTransform.Point> polygon) {
        return polygon.stream().mapToDouble(ImageTransform.Point::y).max().orElse(0);
    }

    record Line(String text, double confidence, List<ImageTransform.Point> polygon) {
    }
}
