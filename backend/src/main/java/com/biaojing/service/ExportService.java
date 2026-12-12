package com.biaojing.service;

import com.biaojing.domain.dto.Dtos;
import com.biaojing.enums.CheckStatus;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * Excel 导出。三张表各有各的读者：
 * 单标签报告给品控，矩阵给项目经理看整体，整改清单给包材供应商。
 */
@Service
@RequiredArgsConstructor
public class ExportService {

    private final CheckService checkService;
    private final MatrixService matrixService;
    private final MigrationService migrationService;

    public byte[] report(Long labelId, String version) {
        Dtos.CheckReport report = checkService.report(labelId, version);
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("核对结论");
            Styles styles = new Styles(wb);

            Row title = sheet.createRow(0);
            title.createCell(0).setCellValue("标镜 · 标签核对报告");
            title.getCell(0).setCellStyle(styles.title);

            Row meta = sheet.createRow(1);
            meta.createCell(0).setCellValue("标签编号");
            meta.createCell(1).setCellValue(nullSafe(report.labelNo()));
            meta.createCell(2).setCellValue("产品");
            meta.createCell(3).setCellValue(nullSafe(report.productName()));
            meta.createCell(4).setCellValue("标准版本");
            meta.createCell(5).setCellValue(version);

            Row stat = sheet.createRow(2);
            stat.createCell(0).setCellValue("总数");
            stat.createCell(1).setCellValue(report.total());
            stat.createCell(2).setCellValue("通过");
            stat.createCell(3).setCellValue(report.passed());
            stat.createCell(4).setCellValue("不一致");
            stat.createCell(5).setCellValue(report.mismatch());
            stat.createCell(6).setCellValue("需核实");
            stat.createCell(7).setCellValue(report.needVerify());
            stat.createCell(8).setCellValue("信息不足");
            stat.createCell(9).setCellValue(report.insufficient());

            String[] head = {"规则编号", "规则名称", "状态", "严重度", "条款号", "实际值", "期望值", "问题说明", "条款要点"};
            Row header = sheet.createRow(4);
            for (int i = 0; i < head.length; i++) {
                Cell c = header.createCell(i);
                c.setCellValue(head[i]);
                c.setCellStyle(styles.header);
            }

            int r = 5;
            for (Dtos.IssueView issue : report.issues()) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(nullSafe(issue.ruleCode()));
                row.createCell(1).setCellValue(nullSafe(issue.ruleName()));
                Cell statusCell = row.createCell(2);
                statusCell.setCellValue(nullSafe(issue.statusLabel()));
                statusCell.setCellStyle(styles.status(CheckStatus.of(issue.status())));
                row.createCell(3).setCellValue(nullSafe(issue.severity()));
                row.createCell(4).setCellValue(nullSafe(issue.clauseNo()));
                row.createCell(5).setCellValue(nullSafe(issue.actualValue()));
                row.createCell(6).setCellValue(nullSafe(issue.expectedValue()));
                row.createCell(7).setCellValue(nullSafe(issue.humanText()));
                row.createCell(8).setCellValue(nullSafe(issue.clauseText()));
            }

            Row notice = sheet.createRow(r + 1);
            notice.createCell(0).setCellValue(report.safeNotice());
            notice.getCell(0).setCellStyle(styles.notice);

            int[] widths = {16, 30, 10, 10, 10, 30, 30, 40, 50};
            for (int i = 0; i < widths.length; i++) {
                sheet.setColumnWidth(i, widths[i] * 256);
            }
            return write(wb);
        } catch (IOException e) {
            throw new IllegalStateException("报告导出失败", e);
        }
    }

    public byte[] matrix(String version) {
        Dtos.MatrixView view = matrixService.build(version);
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("批量矩阵");
            Styles styles = new Styles(wb);

            int col = 0;
            Row header = sheet.createRow(0);
            for (String fixed : new String[]{"标签编号", "产品", "SKU", "品类", "包材状态"}) {
                Cell c = header.createCell(col++);
                c.setCellValue(fixed);
                c.setCellStyle(styles.header);
            }
            for (String code : view.ruleCodes()) {
                Cell c = header.createCell(col++);
                c.setCellValue(code);
                c.setCellStyle(styles.header);
            }

            int r = 1;
            for (Dtos.MatrixRow row : view.rows()) {
                Row x = sheet.createRow(r++);
                x.createCell(0).setCellValue(nullSafe(row.labelNo()));
                x.createCell(1).setCellValue(nullSafe(row.productName()));
                x.createCell(2).setCellValue(nullSafe(row.skuCode()));
                x.createCell(3).setCellValue(nullSafe(row.category()));
                x.createCell(4).setCellValue(nullSafe(row.packagingStatus()));
                for (int i = 0; i < row.statuses().size(); i++) {
                    String status = row.statuses().get(i);
                    Cell c = x.createCell(5 + i);
                    c.setCellValue(status == null || status.isBlank()
                            ? "—" : CheckStatus.of(status).getLabel());
                    if (status != null && !status.isBlank()) {
                        c.setCellStyle(styles.status(CheckStatus.of(status)));
                    }
                }
            }
            sheet.setColumnWidth(0, 16 * 256);
            sheet.setColumnWidth(1, 20 * 256);
            sheet.setColumnWidth(4, 14 * 256);
            for (int i = 5; i <= col; i++) {
                sheet.setColumnWidth(i, 12 * 256);
            }
            return write(wb);
        } catch (IOException e) {
            throw new IllegalStateException("矩阵导出失败", e);
        }
    }

    public byte[] migration(Long labelId, String from, String to) {
        List<Dtos.MigrationItemView> items = migrationService.items(labelId, from, to);
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("整改清单");
            Styles styles = new Styles(wb);
            String[] head = {"规则编号", "规则名称", "变化类型", "受影响字段", "整改动作", "旧条款", "新条款", "已完成"};
            Row header = sheet.createRow(0);
            for (int i = 0; i < head.length; i++) {
                Cell c = header.createCell(i);
                c.setCellValue(head[i]);
                c.setCellStyle(styles.header);
            }
            int r = 1;
            for (Dtos.MigrationItemView item : items) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(nullSafe(item.ruleCode()));
                row.createCell(1).setCellValue(nullSafe(item.ruleName()));
                row.createCell(2).setCellValue(nullSafe(item.changeType()));
                row.createCell(3).setCellValue(nullSafe(item.affectedField()));
                row.createCell(4).setCellValue(nullSafe(item.action()));
                row.createCell(5).setCellValue(nullSafe(item.clauseOld()));
                row.createCell(6).setCellValue(nullSafe(item.clauseNew()));
                row.createCell(7).setCellValue(Boolean.TRUE.equals(item.done()) ? "是" : "否");
            }
            int[] widths = {16, 30, 12, 18, 40, 10, 10, 10};
            for (int i = 0; i < widths.length; i++) {
                sheet.setColumnWidth(i, widths[i] * 256);
            }
            return write(wb);
        } catch (IOException e) {
            throw new IllegalStateException("清单导出失败", e);
        }
    }

    private byte[] write(Workbook wb) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out);
        return out.toByteArray();
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    /** 四状态在表里要有颜色，否则打印出来看不出差异 */
    private static final class Styles {
        private final CellStyle title;
        private final CellStyle header;
        private final CellStyle notice;
        private final CellStyle passed;
        private final CellStyle mismatch;
        private final CellStyle needVerify;
        private final CellStyle insufficient;

        Styles(Workbook wb) {
            Font bold = wb.createFont();
            bold.setBold(true);
            title = wb.createCellStyle();
            title.setFont(bold);
            header = wb.createCellStyle();
            header.setFont(bold);
            header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setAlignment(HorizontalAlignment.CENTER);
            header.setVerticalAlignment(VerticalAlignment.CENTER);
            notice = wb.createCellStyle();
            Font small = wb.createFont();
            small.setItalic(true);
            small.setColor(IndexedColors.GREY_50_PERCENT.getIndex());
            notice.setFont(small);
            passed = fill(wb, IndexedColors.LIGHT_GREEN);
            mismatch = fill(wb, IndexedColors.ROSE);
            needVerify = fill(wb, IndexedColors.LIGHT_YELLOW);
            insufficient = fill(wb, IndexedColors.GREY_25_PERCENT);
        }

        private CellStyle fill(Workbook wb, IndexedColors color) {
            CellStyle style = wb.createCellStyle();
            style.setFillForegroundColor(color.getIndex());
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            style.setAlignment(HorizontalAlignment.CENTER);
            return style;
        }

        CellStyle status(CheckStatus status) {
            return switch (status) {
                case PASSED -> passed;
                case MISMATCH -> mismatch;
                case NEED_VERIFY -> needVerify;
                default -> insufficient;
            };
        }
    }
}
