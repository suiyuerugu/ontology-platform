package com.ontomind.skill.service;

import com.ontomind.skill.model.Skill;

import java.util.List;

/**
 * 技能服务接口
 */
public interface SkillService {

    /**
     * 创建技能
     */
    Skill create(Skill skill);

    /**
     * 查询所有技能
     */
    List<Skill> findAll();

    /**
     * 根据ID查询技能
     */
    Skill findById(String id);

    /**
     * 根据本体ID查询技能列表
     */
    List<Skill> findByOntologyId(String ontologyId);

    /**
     * 更新技能
     */
    Skill update(String id, Skill skill);

    /**
     * 删除技能
     */
    void delete(String id);

    /**
     * 执行技能
     */
    java.util.Map<String, Object> execute(String id, java.util.Map<String, Object> input);
}
