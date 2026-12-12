package com.biaojing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.biaojing.domain.entity.RuleVersionBinding;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface RuleVersionBindingMapper extends BaseMapper<RuleVersionBinding> {

    /**
     * 取某规则在某标准版本下的全部绑定（含已停用）。
     * 发布新版本时要先把旧的绑定停掉，否则同一版本会同时命中两条规则，
     * 一条规则出两个结论，报告里会重复。
     */
    @Select("""
            select b.*
              from rule_version_binding b
              join rule r on r.id = b.rule_id
             where r.rule_code = #{ruleCode}
               and b.standard_version = #{version}
            """)
    List<RuleVersionBinding> selectByRuleCodeAndVersion(@Param("ruleCode") String ruleCode,
                                                        @Param("version") String version);

    @Select("select * from rule_version_binding where rule_id = #{ruleId}")
    List<RuleVersionBinding> selectByRuleId(@Param("ruleId") Long ruleId);
}
