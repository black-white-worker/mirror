package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.domain.entity.Clause;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.LabelField;
import com.biaojing.domain.entity.RuleEntity;
import com.biaojing.domain.entity.RuleVersionBinding;
import com.biaojing.domain.entity.SkuLedger;
import com.biaojing.mapper.ClauseMapper;
import com.biaojing.mapper.LabelFieldMapper;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.mapper.RuleMapper;
import com.biaojing.mapper.RuleVersionBindingMapper;
import com.biaojing.mapper.SkuLedgerMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 种子数据：首次启动且规则表为空时导入。
 * 规则与样本都放在 resources/rules 下，改样例不用改代码。
 */
@Slf4j
@Component
@Order(0)
@RequiredArgsConstructor
public class SeedService implements ApplicationRunner {

    private final RuleMapper ruleMapper;
    private final RuleVersionBindingMapper bindingMapper;
    private final LabelMapper labelMapper;
    private final LabelFieldMapper fieldMapper;
    private final SkuLedgerMapper ledgerMapper;
    private final ClauseMapper clauseMapper;
    private final ObjectMapper objectMapper;

    @Value("${app.seed.enabled:true}")
    private boolean enabled;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!enabled) {
            return;
        }
        if (ruleMapper.selectCount(null) > 0) {
            log.info("规则表非空，跳过种子数据");
            return;
        }
        seedRules();
        seedClauses();
        seedLabels();
        seedLedger();
        log.info("种子数据导入完成");
    }

    private void seedRules() throws Exception {
        int total = importRules("rules/sample-rules.json");
        // 第二批规则单独一个文件，避免每次改规则都去动那个已经很长的文件
        if (getClass().getClassLoader().getResource("rules/sample-rules-extra.json") != null) {
            total += importRules("rules/sample-rules-extra.json");
        }
        log.info("导入规则 {} 条", total);
    }

    private int importRules(String path) throws Exception {
        JsonNode array = read(path);
        for (JsonNode node : array) {
            RuleEntity rule = new RuleEntity();
            rule.setRuleCode(text(node, "ruleCode"));
            rule.setRuleName(text(node, "ruleName"));
            rule.setStandardCode(text(node, "standardCode"));
            rule.setStandardVersion(text(node, "standardVersion"));
            rule.setClauseNo(text(node, "clauseNo"));
            rule.setCategoryScope(text(node, "categoryScope"));
            rule.setCheckType(text(node, "checkType") == null ? "COMBINE" : text(node, "checkType"));
            rule.setMeasurementBasis(text(node, "measurementBasis") == null ? "NONE" : text(node, "measurementBasis"));
            rule.setSeverity(text(node, "severity") == null ? "ERROR" : text(node, "severity"));
            rule.setActionLevel(text(node, "actionLevel") == null ? "MUST_FIX" : text(node, "actionLevel"));
            rule.setExpectedDesc(text(node, "expectedDesc"));
            rule.setHumanText(text(node, "humanText"));
            rule.setEvidenceRef(text(node, "evidenceRef"));
            rule.setEnabled(1);
            rule.setVersion(node.path("version").asInt(1));
            rule.setConditionJson(objectMapper.writeValueAsString(node.get("condition")));
            ruleMapper.insert(rule);

            JsonNode bindings = node.get("bindings");
            if (bindings != null && bindings.isArray()) {
                for (JsonNode b : bindings) {
                    RuleVersionBinding binding = new RuleVersionBinding();
                    binding.setRuleId(rule.getId());
                    binding.setStandardVersion(b.asText());
                    binding.setStatus("ENABLED");
                    bindingMapper.insert(binding);
                }
            }
        }
        return array.size();
    }

    private void seedClauses() throws Exception {
        if (clauseMapper.selectCount(null) > 0) {
            return;
        }
        JsonNode array = read("rules/clauses.json");
        for (JsonNode node : array) {
            Clause clause = new Clause();
            clause.setStandardCode(text(node, "standardCode"));
            clause.setStandardVersion(text(node, "standardVersion"));
            clause.setClauseNo(text(node, "clauseNo"));
            clause.setClauseText(text(node, "clauseText"));
            clause.setScope(text(node, "scope"));
            clause.setSourceUrl(text(node, "sourceUrl"));
            clauseMapper.insert(clause);
        }
        log.info("导入条款 {} 条（要点摘录，非标准原文）", array.size());
    }

    private void seedLabels() throws Exception {
        JsonNode array = read("rules/sample-labels.json");
        for (JsonNode node : array) {
            Label label = new Label();
            label.setLabelNo(text(node, "labelNo"));
            label.setProductName(text(node, "productName"));
            label.setCategory(text(node, "category"));
            label.setSkuCode(text(node, "skuCode"));
            label.setNetContent(text(node, "netContent"));
            label.setRawText(text(node, "rawText"));
            label.setSource(text(node, "source") == null ? "TEXT" : text(node, "source"));
            label.setStatus("SEEDED");
            String productionDate = text(node, "productionDate");
            if (productionDate != null) {
                label.setProductionDate(LocalDate.parse(productionDate));
            }
            label.setShelfLifeDays(node.path("shelfLifeDays").asInt(0));
            labelMapper.insert(label);

            JsonNode fields = node.get("fields");
            if (fields == null || !fields.isArray()) {
                continue;
            }
            for (JsonNode f : fields) {
                LabelField field = new LabelField();
                field.setLabelId(label.getId());
                field.setFieldKey(text(f, "fieldKey"));
                field.setFieldLabel(text(f, "fieldLabel"));
                field.setFieldValue(text(f, "fieldValue"));
                field.setUnit(text(f, "unit"));
                if (f.hasNonNull("numericValue")) {
                    field.setNumericValue(new BigDecimal(f.get("numericValue").asText()));
                }
                field.setConfidence(f.hasNonNull("confidence")
                        ? new BigDecimal(f.get("confidence").asText()) : BigDecimal.ONE);
                field.setManualCorrected(0);
                field.setImagePage(0);
                fieldMapper.insert(field);
            }
        }
        log.info("导入样本标签 {} 个", array.size());
    }

    private void seedLedger() {
        if (ledgerMapper.selectCount(null) > 0) {
            return;
        }
        String[][] rows = {
                {"SKU-CAKE-001", "酥皮桃酥", "PKG-A", "1200", "2027-02-10", "180", "商超", "10",
                        "先改：配料表删除“零添加防腐剂”，补糖与到期日"},
                {"SKU-BISCUIT-004", "咸味苏打饼干", "PKG-A", "2100", "2027-01-10", "180", "商超", "30",
                        "先改：更正生产许可证编号（少两位数字）"},
                {"SKU-CAKE-003", "礼盒黄油曲奇", "PKG-B", "860", "2027-05-20", "120", "礼盒渠道", "20",
                        "先改：删除“不添加香精”，补生产日期与糖"},
                {"SKU-DRINK-005", "0 糖 0 卡气泡水", "PKG-C", "4600", "2027-05-06", "270", "便利店", "5",
                        "先改：删除“0糖0卡”声称或下调糖含量至 0.5g 以下"},
                {"SKU-DRINK-002", "柠檬红茶饮料", "PKG-A", "3400", "2027-04-01", "365", "便利店", "40",
                        "排后：新标生产批次已合规，仅需复核糖标示"},
                {"SKU-CAKE-006", "草莓夹心蛋糕", "PKG-B", "900", "2027-06-01", "90", "烘焙门店", "60",
                        "排后：新标批次已合规，关注冷藏链路"}
        };
        for (String[] r : rows) {
            SkuLedger ledger = new SkuLedger();
            ledger.setSkuCode(r[0]);
            ledger.setProductName(r[1]);
            ledger.setPackagingVersion(r[2]);
            ledger.setStockQty(Integer.parseInt(r[3]));
            ledger.setProductionDate(LocalDate.parse(r[4]));
            ledger.setShelfLifeDays(Integer.parseInt(r[5]));
            ledger.setChannel(r[6]);
            ledger.setPriority(Integer.parseInt(r[7]));
            ledger.setPlanAction(r[8]);
            ledgerMapper.insert(ledger);
        }
    }

    private JsonNode read(String path) throws Exception {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return objectMapper.readTree(in);
        }
    }

    private String text(JsonNode node, String key) {
        JsonNode v = node.get(key);
        return v == null || v.isNull() ? null : v.asText();
    }
}
