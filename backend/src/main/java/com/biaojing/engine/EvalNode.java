package com.biaojing.engine;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 求值轨迹节点。四状态传播的真实来源，序列化后就是 trace_json。
 * state: TRUE / FALSE / UNKNOWN
 * reason: MISSING（缺字段） / UNPARSEABLE（值无法判定） / NONE
 */
@Data
public class EvalNode {

    private String op;
    private String field;
    private String actual;
    private String expected;
    private String state;
    private String reason;
    private String message;
    private List<EvalNode> children = new ArrayList<>();

    public static EvalNode unknown(String reason, String message) {
        EvalNode n = new EvalNode();
        n.state = "UNKNOWN";
        n.reason = reason;
        n.message = message;
        return n;
    }
}
