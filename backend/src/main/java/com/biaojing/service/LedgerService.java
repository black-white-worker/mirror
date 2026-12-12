package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.JudgeSettings;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.SkuLedger;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.mapper.SkuLedgerMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 换版台账与过渡期判定。
 * 三个结论对应总局实施问答的三种情形，不掺主观建议；
 * 第三层"标签与生产包材是否对齐"在这里给结论，矩阵页直接复用。
 */
@Service
@RequiredArgsConstructor
public class LedgerService {

    /** 新旧标准同日实施日期（2027-03-16），可由配置覆盖 */
    private final JudgeSettings judge;

    private final SkuLedgerMapper ledgerMapper;
    private final LabelMapper labelMapper;

    public LocalDate implementDate() {
        return LocalDate.parse(judge.implementDate());
    }

    public List<Dtos.LedgerRow> list() {
        List<SkuLedger> rows = ledgerMapper.selectList(Wrappers.<SkuLedger>lambdaQuery()
                .orderByAsc(SkuLedger::getPriority)
                .orderByAsc(SkuLedger::getStockQty));
        List<Dtos.LedgerRow> result = new ArrayList<>();
        for (SkuLedger row : rows) {
            Dtos.TransitionResult t = transition(row.getProductionDate(), row.getShelfLifeDays(), false);
            Label label = labelMapper.selectOne(Wrappers.<Label>lambdaQuery()
                    .eq(Label::getSkuCode, row.getSkuCode())
                    .orderByDesc(Label::getId)
                    .last("limit 1"));
            result.add(new Dtos.LedgerRow(row.getId(), row.getSkuCode(), row.getProductName(),
                    row.getPackagingVersion(), row.getStockQty(),
                    row.getProductionDate() == null ? null : row.getProductionDate().toString(),
                    row.getShelfLifeDays(), row.getChannel(), row.getPriority(),
                    row.getPlanAction(), t.conclusion(),
                    label == null ? null : label.getLabelNo(),
                    packagingStatus(row)));
        }
        result.sort(Comparator.comparing(Dtos.LedgerRow::priority,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    /**
     * 过渡期判定：
     * 生产日期 ≥ 2027-03-16 → 按新标执行
     * 生产日期 < 实施日 且 含禁止性用语 → 2027-03-16 起禁售
     * 其余 → 可售至保质期届满
     */
    public Dtos.TransitionResult transition(LocalDate productionDate, Integer shelfLifeDays,
                                            Boolean forbiddenWording) {
        LocalDate implement = implementDate();
        if (productionDate == null) {
            return new Dtos.TransitionResult("信息不足", "缺少生产日期，无法判定适用哪一版", null, null);
        }
        String expiry = shelfLifeDays == null ? null : productionDate.plusDays(shelfLifeDays).toString();
        if (!productionDate.isBefore(implement)) {
            return new Dtos.TransitionResult("按新标执行",
                    "生产日期在 " + implement + " 及以后，全部按新标准执行", null, expiry);
        }
        if (Boolean.TRUE.equals(forbiddenWording)) {
            // 即使禁售，到期日也要给出来：厂家要算包材报废与新标切换的时间窗
            return new Dtos.TransitionResult(implement + " 起禁售",
                    "实施日前生产但含“零添加/不添加”等禁止性用语，不适用销售至保质期届满",
                    implement.toString(), expiry);
        }
        return new Dtos.TransitionResult("可售至保质期届满",
                "属一般标示要求情形，可在保质期内继续销售", null, expiry);
    }

    /** 第三层一致性：标签与生产包材是否对得上（按台账的整改动作判断） */
    public String packagingStatus(String skuCode) {
        if (skuCode == null || skuCode.isBlank()) {
            return "未绑定 SKU";
        }
        SkuLedger row = ledgerMapper.selectOne(Wrappers.<SkuLedger>lambdaQuery()
                .eq(SkuLedger::getSkuCode, skuCode)
                .last("limit 1"));
        return packagingStatus(row);
    }

    private String packagingStatus(SkuLedger row) {
        if (row == null) {
            return "未登记包材";
        }
        String action = row.getPlanAction() == null ? "" : row.getPlanAction();
        if (action.startsWith("先改")) {
            return "包材待换";
        }
        return "包材已对齐";
    }
}
