package com.biaojing.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.biaojing.domain.entity.RuleEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface RuleMapper extends BaseMapper<RuleEntity> {

    /**
     * 取某个标准版本下启用的规则。
     * 绑定表决定“这条规则在这个版本是否生效”，规则表只存规则本体，
     * 两者分开以后，换版 diff 才有对齐依据。
     */
    @Select("""
            select r.*
              from rule r
              join rule_version_binding b on b.rule_id = r.id
             where b.standard_version = #{version}
               and b.status = 'ENABLED'
               and r.enabled = 1
               and (r.category_scope is null
                    or r.category_scope = ''
                    or r.category_scope like concat('%', #{category}, '%'))
             order by r.rule_code
            """)
    List<RuleEntity> selectEnabledByVersion(@Param("version") String version,
                                            @Param("category") String category);

    @Select("select * from rule where rule_code = #{ruleCode} order by version desc")
    List<RuleEntity> selectAllVersions(@Param("ruleCode") String ruleCode);

    /**
     * 按绑定版本取规则（含已停用），用于规则实验室列表。
     * 不能用 rule.standard_version 字段过滤：一条规则可同时绑 2011 与 2025，
     * 那个字段是逗号拼接的说明文字，不是查询依据。
     */
    @Select("""
            select r.*
              from rule r
              join rule_version_binding b on b.rule_id = r.id
             where b.standard_version = #{version}
             order by r.rule_code, r.version desc
            """)
    List<RuleEntity> selectByBindingVersion(@Param("version") String version);

    /** 某规则在某标准版本下当前生效的版本（沙箱取基线用） */
    @Select("""
            select r.*
              from rule r
              join rule_version_binding b on b.rule_id = r.id
             where r.rule_code = #{ruleCode}
               and b.standard_version = #{version}
               and b.status = 'ENABLED'
               and r.enabled = 1
             order by r.version desc
             limit 1
            """)
    RuleEntity selectActiveByCodeAndVersion(@Param("ruleCode") String ruleCode,
                                            @Param("version") String version);
}
