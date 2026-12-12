package com.biaojing.service;

import com.biaojing.common.JudgeSettings;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.Label;
import com.biaojing.domain.entity.SkuLedger;
import com.biaojing.mapper.LabelMapper;
import com.biaojing.mapper.SkuLedgerMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 换版台账与过渡期判定的回归测试。
 * 三个结论直接对应监管问答的三种情形，写错一个字，厂家就可能提前销毁或违规销售，
 * 所以每个分支都要有断言，禁售分支还必须同时给到期日（算包材报废窗口）。
 */
class LedgerServiceTest {

    private SkuLedgerMapper ledgerMapper;
    private LabelMapper labelMapper;
    private LedgerService service;

    @BeforeEach
    void setUp() {
        ledgerMapper = mock(SkuLedgerMapper.class);
        labelMapper = mock(LabelMapper.class);
        service = new LedgerService(new JudgeSettings(0.85, "2027-03-16"), ledgerMapper, labelMapper);
    }

    @Test
    @DisplayName("实施日来自配置，不写死在代码里")
    void implementDateFromSettings() {
        assertThat(service.implementDate()).isEqualTo(LocalDate.of(2027, 3, 16));
    }

    @Test
    @DisplayName("生产日期在实施日及以后：按新标执行，只给到期日")
    void transitionAfterImplement() {
        Dtos.TransitionResult result = service.transition(LocalDate.of(2027, 3, 16), 180, true);

        assertThat(result.conclusion()).isEqualTo("按新标执行");
        assertThat(result.stopSaleDate()).isNull();
        assertThat(result.expiryDate()).isEqualTo("2027-09-12");
    }

    @Test
    @DisplayName("实施日前生产且含禁止性用语：实施日起禁售，到期日照给")
    void transitionForbiddenWording() {
        Dtos.TransitionResult result = service.transition(LocalDate.of(2027, 3, 1), 180, true);

        assertThat(result.conclusion()).isEqualTo("2027-03-16 起禁售");
        assertThat(result.stopSaleDate()).isEqualTo("2027-03-16");
        assertThat(result.expiryDate()).isEqualTo("2027-08-28");
        assertThat(result.reason()).contains("禁止性用语");
    }

    @Test
    @DisplayName("实施日前生产的一般情形：可售至保质期届满")
    void transitionGeneralCase() {
        Dtos.TransitionResult result = service.transition(LocalDate.of(2027, 3, 1), 180, false);

        assertThat(result.conclusion()).isEqualTo("可售至保质期届满");
        assertThat(result.stopSaleDate()).isNull();
        assertThat(result.expiryDate()).isEqualTo("2027-08-28");
    }

    @Test
    @DisplayName("缺生产日期：信息不足，不能猜一个结论")
    void transitionMissingDate() {
        Dtos.TransitionResult result = service.transition(null, 180, true);

        assertThat(result.conclusion()).isEqualTo("信息不足");
        assertThat(result.expiryDate()).isNull();
        assertThat(result.reason()).contains("缺少生产日期");
    }

    @Test
    @DisplayName("缺保质期：结论照给，但到期日为空，前端要显示为「—」")
    void transitionWithoutShelfLife() {
        Dtos.TransitionResult result = service.transition(LocalDate.of(2027, 4, 1), null, false);
        assertThat(result.conclusion()).isEqualTo("按新标执行");
        assertThat(result.expiryDate()).isNull();
    }

    @Test
    @DisplayName("台账列表：按优先级排序、关联最新标签编号、带出包材状态")
    void listJoinsLabelAndPackaging() {
        SkuLedger late = ledger("SKU-B", "曲奇", "PKG-B", 20, "排后：新标批次已合规");
        SkuLedger urgent = ledger("SKU-A", "桃酥", "PKG-A", 10, "先改：删除零添加");
        when(ledgerMapper.selectList(any())).thenReturn(List.of(urgent, late));

        Label label = new Label();
        label.setLabelNo("L-001");
        when(labelMapper.selectOne(any())).thenReturn(label, (Label) null);

        List<Dtos.LedgerRow> rows = service.list();

        assertThat(rows).extracting(Dtos.LedgerRow::skuCode).containsExactly("SKU-A", "SKU-B");
        assertThat(rows.get(0).packagingStatus()).isEqualTo("包材待换");
        assertThat(rows.get(0).labelNo()).isEqualTo("L-001");
        assertThat(rows.get(1).packagingStatus()).isEqualTo("包材已对齐");
        assertThat(rows.get(1).labelNo()).isNull();
        assertThat(rows.get(0).transition()).isNotBlank();
    }

    @Test
    @DisplayName("包材状态：未绑 SKU / 未登记包材 / 待换 / 已对齐 四种口径")
    void packagingStatusVariants() {
        assertThat(service.packagingStatus(null)).isEqualTo("未绑定 SKU");
        assertThat(service.packagingStatus("  ")).isEqualTo("未绑定 SKU");

        when(ledgerMapper.selectOne(any())).thenReturn(null);
        assertThat(service.packagingStatus("SKU-X")).isEqualTo("未登记包材");

        when(ledgerMapper.selectOne(any())).thenReturn(ledger("SKU-Y", "蛋糕", "PKG", 10, "先改：补糖"));
        assertThat(service.packagingStatus("SKU-Y")).isEqualTo("包材待换");
    }

    private static SkuLedger ledger(String sku, String name, String pkg, int priority, String action) {
        SkuLedger row = new SkuLedger();
        row.setSkuCode(sku);
        row.setProductName(name);
        row.setPackagingVersion(pkg);
        row.setStockQty(1200);
        row.setProductionDate(LocalDate.of(2027, 2, 10));
        row.setShelfLifeDays(180);
        row.setChannel("商超");
        row.setPriority(priority);
        row.setPlanAction(action);
        return row;
    }
}
