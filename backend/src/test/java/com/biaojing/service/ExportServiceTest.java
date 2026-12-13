package com.biaojing.service;

import com.biaojing.domain.dto.Dtos;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Excel 导出的回归测试。
 * 评委与品控真的会打开这三份表，所以测的不是"有没有字节"，
 * 而是表头、四状态文案、免责声明、空单元格占位是否都在。
 */
class ExportServiceTest {

    private CheckService checkService;
    private MatrixService matrixService;
    private MigrationService migrationService;
    private ExportService service;

    @BeforeEach
    void setUp() {
        checkService = mock(CheckService.class);
        matrixService = mock(MatrixService.class);
        migrationService = mock(MigrationService.class);
        service = new ExportService(checkService, matrixService, migrationService);
    }

    @Test
    @DisplayName("报告：标题、四项统计、问题行、免责声明齐全，状态列有底色")
    void reportWorkbook() throws Exception {
        Dtos.IssueView issue = new Dtos.IssueView("BJ-ALG-001", "禁用零添加", "MISMATCH", "不一致",
                "ERROR", "4.4", "配料含禁止性用语", "零添加防腐剂", "不得出现", "ingredient_text",
                null, "要点摘录：禁止使用「零添加」", "配料表不得出现零添加", "MUST_FIX",
                "删除“零添加防腐剂”表述");
        Dtos.CheckReport report = new Dtos.CheckReport(1L, "L-001", "酥皮桃酥", "糕点", "2025",
                2, 1, 1, 0, 0, List.of(issue), "2026-12-12 20:00:00", null, CheckService.SAFE_NOTICE);
        when(checkService.report(1L, "2025")).thenReturn(report);

        byte[] bytes = service.report(1L, "2025");
        assertThat(bytes).isNotEmpty();
        assertThat(bytes[0]).isEqualTo((byte) 'P');   // xlsx 本质是 zip

        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = wb.getSheet("核对结论");
            assertThat(sheet).isNotNull();
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).contains("标镜");
            assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("L-001");
            assertThat(sheet.getRow(2).getCell(1).getNumericCellValue()).isEqualTo(2);
            assertThat(sheet.getRow(2).getCell(3).getNumericCellValue()).isEqualTo(1);

            Row header = sheet.getRow(4);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("规则编号");
            assertThat(header.getCell(8).getStringCellValue()).isEqualTo("条款要点");

            Row data = sheet.getRow(5);
            assertThat(data.getCell(0).getStringCellValue()).isEqualTo("BJ-ALG-001");
            assertThat(data.getCell(2).getStringCellValue()).isEqualTo("不一致");
            assertThat(data.getCell(8).getStringCellValue()).contains("零添加");
            // 不一致要带底色，否则打印出来看不出差异
            assertThat(data.getCell(2).getCellStyle().getFillForegroundColor()).isNotZero();

            boolean noticeFound = false;
            for (int i = 6; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row != null && row.getCell(0) != null
                        && row.getCell(0).getStringCellValue().contains("不构成合规认定")) {
                    noticeFound = true;
                }
            }
            assertThat(noticeFound).as("报告必须带免责声明").isTrue();
        }
    }

    @Test
    @DisplayName("矩阵：表头是固定列 + 规则编号，空状态写成「—」，四状态写中文")
    void matrixWorkbook() throws Exception {
        Dtos.MatrixView view = new Dtos.MatrixView("2025", List.of("R1", "R2"),
                List.of("配料规则", "营养规则"),
                List.of(new Dtos.MatrixRow(1L, "L-001", "酥皮桃酥", "SKU-1", "糕点",
                        List.of("MISMATCH", ""), 1, 1, 0, 0, 0, "包材待换")),
                new Dtos.MatrixSummary(1, 1, 1, 1, 0, 0, 0, 1),
                "2026-12-12 20:00:00");
        when(matrixService.build("2025")).thenReturn(view);

        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(service.matrix("2025")))) {
            Sheet sheet = wb.getSheet("批量矩阵");
            Row header = sheet.getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("标签编号");
            assertThat(header.getCell(4).getStringCellValue()).isEqualTo("包材状态");
            assertThat(header.getCell(5).getStringCellValue()).isEqualTo("R1");
            assertThat(header.getCell(6).getStringCellValue()).isEqualTo("R2");

            Row row = sheet.getRow(1);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("L-001");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("包材待换");
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("不一致");
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("—");
        }
    }

    @Test
    @DisplayName("整改清单：完成状态写成 是/否，旧新条款分列")
    void migrationWorkbook() throws Exception {
        when(migrationService.items(1L, "2011", "2025")).thenReturn(List.of(
                new Dtos.MigrationItemView(1L, "A", "配料规则", "MODIFIED", "ingredient_text",
                        "配料表需改正", "4.1.3", "4.2", "MISMATCH", "PASSED", true),
                new Dtos.MigrationItemView(2L, "C", "日期规则", "ADDED", "shelf_life_end",
                        "日期区域需补标保质期到期日", null, "4.3.1", null, "MISMATCH", false)));

        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(service.migration(1L, "2011", "2025")))) {
            Sheet sheet = wb.getSheet("整改清单");
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("规则编号");
            assertThat(sheet.getRow(1).getCell(7).getStringCellValue()).isEqualTo("是");
            assertThat(sheet.getRow(2).getCell(7).getStringCellValue()).isEqualTo("否");
            assertThat(sheet.getRow(2).getCell(6).getStringCellValue()).isEqualTo("4.3.1");
            assertThat(sheet.getRow(2).getCell(5).getStringCellValue()).isEmpty();
        }
    }
}
