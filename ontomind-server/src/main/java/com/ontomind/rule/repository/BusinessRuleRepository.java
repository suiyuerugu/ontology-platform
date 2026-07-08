package com.ontomind.rule.repository;

import com.ontomind.rule.model.BusinessRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 业务规则数据访问层
 */
@Repository
public interface BusinessRuleRepository extends JpaRepository<BusinessRule, String> {

    /**
     * 根据本体ID查找规则列表
     */
    List<BusinessRule> findByOntologyId(String ontologyId);

    /**
     * 根据本体ID和状态查找规则列表
     */
    List<BusinessRule> findByOntologyIdAndStatus(String ontologyId, BusinessRule.RuleStatus status);

    /**
     * 根据本体ID和类型查找规则列表
     */
    List<BusinessRule> findByOntologyIdAndType(String ontologyId, BusinessRule.RuleType type);

    /**
     * 根据类型统计规则数量
     */
    long countByType(BusinessRule.RuleType type);
}
