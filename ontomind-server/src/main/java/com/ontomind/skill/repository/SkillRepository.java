package com.ontomind.skill.repository;

import com.ontomind.skill.model.Skill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 技能数据访问层
 */
@Repository
public interface SkillRepository extends JpaRepository<Skill, String> {

    /**
     * 根据本体ID查找技能列表
     */
    List<Skill> findByOntologyId(String ontologyId);

    /**
     * 根据本体ID和状态查找技能列表
     */
    List<Skill> findByOntologyIdAndStatus(String ontologyId, Skill.SkillStatus status);
}
