package com.biaojing.engine;

/**
 * 固定策略接口。规则 JSON 表达不了的算法（能量折算、NRV 百分比、复合配料展开）
 * 走这里，用代码实现但对外仍是一个可声明的算子，不写死在某个规则里。
 */
public interface StrategyHandler {

    /** 策略名，与规则 JSON 的 strategy 字段对应，大写 */
    String name();

    StrategyResult apply(EvalContext ctx, ConditionNode node);

    record StrategyResult(String state, String actual, String expected, String message, String reason) {

        public static StrategyResult of(boolean ok, String actual, String expected, String message) {
            return new StrategyResult(ok ? "TRUE" : "FALSE", actual, expected, message, "NONE");
        }

        public static StrategyResult insufficient(String actual, String expected, String message) {
            return new StrategyResult("UNKNOWN", actual, expected, message, "MISSING");
        }

        public static StrategyResult unverifiable(String actual, String expected, String message) {
            return new StrategyResult("UNKNOWN", actual, expected, message, "UNPARSEABLE");
        }
    }
}
