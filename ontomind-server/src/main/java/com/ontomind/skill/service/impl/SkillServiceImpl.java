package com.ontomind.skill.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ontomind.common.exception.BusinessException;
import com.ontomind.common.exception.NotFoundException;
import com.ontomind.skill.model.Skill;
import com.ontomind.skill.repository.SkillRepository;
import com.ontomind.skill.service.SkillService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * 技能服务实现
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SkillServiceImpl implements SkillService {

    private final SkillRepository skillRepository;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public Skill create(Skill skill) {
        Skill saved = skillRepository.save(skill);
        log.info("技能创建成功: {} ({})", saved.getName(), saved.getId());
        return saved;
    }

    @Override
    public List<Skill> findAll() {
        return skillRepository.findAll();
    }

    @Override
    public Skill findById(String id) {
        return skillRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("技能", id));
    }

    @Override
    public List<Skill> findByOntologyId(String ontologyId) {
        return skillRepository.findByOntologyId(ontologyId);
    }

    @Override
    @Transactional
    public Skill update(String id, Skill skill) {
        Skill existing = findById(id);
        if (skill.getName() != null) {
            existing.setName(skill.getName());
        }
        if (skill.getDescription() != null) {
            existing.setDescription(skill.getDescription());
        }
        if (skill.getVersion() != null) {
            existing.setVersion(skill.getVersion());
        }
        if (skill.getInputSchemaJson() != null) {
            existing.setInputSchemaJson(skill.getInputSchemaJson());
        }
        if (skill.getOutputSchemaJson() != null) {
            existing.setOutputSchemaJson(skill.getOutputSchemaJson());
        }
        if (skill.getStepsJson() != null) {
            existing.setStepsJson(skill.getStepsJson());
        }
        if (skill.getExecutionMode() != null) {
            existing.setExecutionMode(skill.getExecutionMode());
        }
        if (skill.getStatus() != null) {
            existing.setStatus(skill.getStatus());
        }
        Skill saved = skillRepository.save(existing);
        log.info("技能更新成功: {} ({})", saved.getName(), saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public void delete(String id) {
        Skill existing = findById(id);
        skillRepository.delete(existing);
        log.info("技能删除成功: {} ({})", existing.getName(), existing.getId());
    }

    @Override
    public Map<String, Object> execute(String id, Map<String, Object> input) {
        Skill skill = findById(id);

        if (skill.getStatus() != Skill.SkillStatus.ACTIVE) {
            throw new BusinessException("技能未激活，无法执行: " + skill.getName());
        }

        log.info("执行技能: {} ({}), 模式: {}", skill.getName(), skill.getId(), skill.getExecutionMode());

        // TODO: 根据执行模式实际调用不同后端
        // AI_AGENT -> 调用 Python Agent 服务
        // API_CALL -> 调用外部 API
        // HUMAN -> 创建人工任务

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("skillId", id);
        result.put("skillName", skill.getName());
        result.put("executionMode", skill.getExecutionMode().name());
        result.put("status", "completed");
        result.put("message", "技能执行完成（模拟结果）");
        result.put("output", Map.of("result", "模拟执行结果"));

        return result;
    }
}
