package com.biaojing.domain.dto;

import java.util.List;

/**
 * 接口出入参集中定义。内部聚合在一个类里，避免为每个小结构建一个文件；
 * 对外字段名一旦被前端消费就不要再改，改动同步改前端。
 */
public final class Dtos {

    private Dtos() {
    }

    /** 新建标签：可以只给 rawText（粘贴文字），也可以给 imageKey（已上传图片） */
    public record CheckRequest(String labelNo, String productName, String category, String skuCode,
                               String netContent, String productionDate, Integer shelfLifeDays,
                               String source, String imageKey, String rawText) {
    }

    /** 单条结论。clauseText 是条款要点摘录（非标准原文），点开条款号时直接展示 */
    public record IssueView(String ruleCode, String ruleName, String status, String statusLabel,
                            String severity, String clauseNo, String humanText, String actualValue,
                            String expectedValue, String evidenceFieldKey, Object trace,
                            String clauseText, String expectedDesc, String actionLevel,
                            String suggestion) {
    }

    public record CheckReport(Long labelId, String labelNo, String productName, String category,
                              String standardVersion, int total, int passed, int mismatch,
                              int needVerify, int insufficient, List<IssueView> issues,
                              String generatedAt, String imageKey, String safeNotice) {
    }

    public record RectifyRequest(String fieldKey, String value) {
    }

    /** 规则新增/修改：conditionJson 是条件树原文，保存前由服务端解析校验 */
    public record RuleDraftRequest(String ruleCode, String ruleName, String standardCode,
                                   String standardVersion, String clauseNo, String categoryScope,
                                   String checkType, String measurementBasis, String severity,
                                   String actionLevel, String conditionJson, String expectedDesc,
                                   String humanText, String evidenceRef, Boolean enabled) {
    }

    public record RectifyResult(String fieldKey, String newValue, boolean consistent,
                                List<IssueView> solved, List<IssueView> remaining,
                                List<IssueView> added, List<String> pendingInfo) {
    }

    public record SandboxRunRequest(String draftJson, String standardVersion) {
    }

    public record SandboxDiffItem(String labelNo, String skuCode, String ruleCode, String changeType,
                                  String beforeStatus, String afterStatus, String beforeLabel,
                                  String afterLabel, String message) {
    }

    public record SandboxRunResult(Long runId, String ruleCode, int affectedLabels, int added,
                                   int disappeared, int changed, List<SandboxDiffItem> items) {
    }

    /** 换版影响项：既能实时算，也能落库成整改清单（planId 非空表示已落库） */
    public record MigrationItemView(Long id, String ruleCode, String ruleName, String changeType,
                                    String affectedField, String action, String clauseOld,
                                    String clauseNew, String beforeStatus, String afterStatus,
                                    Boolean done) {
    }

    public record MigrationResult(Long labelId, String labelNo, String fromVersion, String toVersion,
                                  int added, int removed, int changed, List<MigrationItemView> items,
                                  int persisted) {
    }

    public record TransitionRequest(String productionDate, Integer shelfLifeDays, Boolean forbiddenWording) {
    }

    public record TransitionResult(String conclusion, String reason, String stopSaleDate, String expiryDate) {
    }

    public record LedgerRow(Long id, String skuCode, String productName, String packagingVersion,
                            Integer stockQty, String productionDate, Integer shelfLifeDays,
                            String channel, Integer priority, String planAction, String transition,
                            String labelNo, String packagingStatus) {
    }

    public record FieldView(Long id, String fieldKey, String fieldLabel, String fieldValue, String unit,
                            String numericValue, String confidence, Integer bboxX, Integer bboxY,
                            Integer bboxW, Integer bboxH, Boolean manualCorrected, Boolean lowConfidence) {
    }

    public record ClauseView(Long id, String standardCode, String standardVersion, String clauseNo,
                             String clauseText, String scope, String sourceUrl) {
    }

    /** 批量核对的一行：一个标签 × 全部规则 */
    public record MatrixRow(Long labelId, String labelNo, String productName, String skuCode,
                            String category, List<String> statuses, int passed, int mismatch,
                            int needVerify, int insufficient, int internalIssues,
                            String packagingStatus) {
    }

    public record MatrixSummary(int labels, int issues, int passed, int mismatch, int needVerify,
                                int insufficient, int internalIssues, int packagingPending) {
    }

    public record MatrixView(String standardVersion, List<String> ruleCodes, List<String> ruleNames,
                             List<MatrixRow> rows, MatrixSummary summary, String generatedAt) {
    }

    // ---------------------------------------------------------------- 识别管线（v1.1）

    /** 原图坐标系中的一个点 */
    public record PointView(double x, double y) {
    }

    /** 图片层视图：原图/矫正图/压缩图、尺寸、矫正状态、质量与数据来源 */
    public record ImageLayerView(Long id, String originalKey, String originalUrl, String rectifiedKey,
                                 String rectifiedUrl, String processedKey, int originalWidth,
                                 int originalHeight, int processedWidth, int processedHeight,
                                 boolean rectified, String degradeReason, String qualityJson,
                                 String qualityAdvice, String dataSource, String captureNote) {
    }

    /** 变换对象视图：前端只读原图坐标，这里仅用于排查与答辩展示 */
    public record TransformView(double scale, List<Double> matrix, double cropX, double cropY,
                                double compressRatio) {
    }

    /** 字段层视图：四点框是原图坐标，bboxX/Y/W/H 是兼容老页面的外接矩形 */
    public record RecognitionFieldView(Long id, String fieldKey, String fieldLabel, String rawText,
                                       String fieldValue, String unit, String numericValue,
                                       String confidence, String source, String engine,
                                       List<PointView> bbox, Integer bboxX, Integer bboxY,
                                       Integer bboxW, Integer bboxH, Boolean manualCorrected,
                                       Boolean lowConfidence) {
    }

    /** 原始层视图：每次调用的厂商、请求 ID、耗时、状态与错误 */
    public record OcrCallView(Long id, String provider, String requestId, Integer httpStatus,
                              long elapsedMs, boolean success, String error, String calledAt) {
    }

    /** 一次图片识别的完整结果：三层数据都在这里，页面据此显示“当前数据来源” */
    public record RecognitionView(Long labelId, String labelNo, ImageLayerView image,
                                  TransformView transform, List<RecognitionFieldView> fields,
                                  String dataSource, boolean degraded, String degradeReason,
                                  String qualityAdvice, String warning, List<OcrCallView> calls) {
    }

    /** 人工修正：只传改动的字段与可选的新框，服务端只重算依赖该字段的规则 */
    public record CorrectionRequest(String value, String version, List<PointView> bbox) {
    }

    /** 单条规则在修正前后的结论变化 */
    public record RuleDelta(String ruleCode, String ruleName, String beforeStatus,
                            String afterStatus, String statusLabel, String humanText) {
    }

    public record CorrectionResult(String fieldKey, String fieldValue, boolean manual,
                                   int affectedRules, List<RuleDelta> changes) {
    }

    // ---------------------------------------------------------------- 账号与核对会话（v1.2）

    public record LoginRequest(String username, String password) {
    }

    public record UserView(Long id, String username, String displayName, String role) {
    }

    public record LoginResult(String token, UserView user) {
    }

    /** 会话列表行：不带 payload，列表页只关心摘要 */
    public record SessionSummary(Long id, String standardVersion, String triggerType, String title,
                                 int labelCount, int issueCount, int passed, int mismatch,
                                 int needVerify, int insufficient, int internalIssues,
                                 int packagingPending, String createdAt) {
    }

    /** 新建会话的返回：只回 id 与摘要，前端据此跳详情 */
    public record SessionCreated(Long id, String standardVersion, String triggerType, int labelCount,
                                 int issueCount, String createdAt) {
    }

    /** 会话详情：payload 就是当时的矩阵快照，历史会话不受后续重算影响 */
    public record SessionDetail(SessionSummary summary, MatrixView payload) {
    }
}
