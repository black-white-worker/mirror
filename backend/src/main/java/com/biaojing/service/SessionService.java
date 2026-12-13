package com.biaojing.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.biaojing.common.BizException;
import com.biaojing.common.UserContext;
import com.biaojing.domain.dto.Dtos;
import com.biaojing.domain.entity.CheckSession;
import com.biaojing.domain.entity.Label;
import com.biaojing.mapper.CheckSessionMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 核对会话：把“某一次核对”固化成可回看的历史快照。
 *
 * <p>存储策略是“MySQL 为准、Redis 加速”：会话摘要与行级 payload 都落 MySQL，
 * Redis 只缓存详情 30 分钟。Redis 挂掉最多是详情回源数据库，不会丢会话。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SessionService {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String CACHE_PREFIX = "bj:session:";

    private final CheckSessionMapper sessionMapper;
    private final LabelService labelService;
    private final MatrixService matrixService;
    private final ObjectMapper objectMapper;
    private final StringRedisTemplate redis;

    @Value("${app.session.cache-minutes:30}")
    private long cacheMinutes;

    @Transactional
    public Dtos.SessionCreated create(String version, String triggerType, String title, Long labelId) {
        Long ownerId = requireOwner();
        List<Label> labels = labelId == null
                ? labelService.list()
                : List.of(labelService.get(labelId));
        if (labels.isEmpty()) {
            throw new BizException("当前账号还没有标签，先录入一条再核对");
        }

        Dtos.MatrixView view = matrixService.build(version, labels);
        Dtos.MatrixSummary summary = view.summary();

        CheckSession session = new CheckSession();
        session.setOwnerId(ownerId);
        session.setStandardVersion(version);
        session.setTriggerType(triggerType == null ? "BATCH" : triggerType);
        session.setTitle(title == null || title.isBlank() ? defaultTitle(version, labels) : title);
        session.setLabelCount(summary.labels());
        session.setIssueCount(summary.issues());
        session.setPassed(summary.passed());
        session.setMismatch(summary.mismatch());
        session.setNeedVerify(summary.needVerify());
        session.setInsufficient(summary.insufficient());
        session.setInternalIssues(summary.internalIssues());
        session.setPackagingPending(summary.packagingPending());
        try {
            session.setPayloadJson(objectMapper.writeValueAsString(view));
        } catch (Exception e) {
            throw new BizException("会话快照序列化失败: " + e.getMessage());
        }
        sessionMapper.insert(session);
        writeCache(session);
        return new Dtos.SessionCreated(session.getId(), version, session.getTriggerType(),
                summary.labels(), summary.issues(), session.getCreatedAt() == null
                ? LocalDateTime.now().format(TS) : session.getCreatedAt().format(TS));
    }

    public List<Dtos.SessionSummary> list() {
        Long ownerId = requireOwner();
        return sessionMapper.selectList(Wrappers.<CheckSession>lambdaQuery()
                        .eq(CheckSession::getOwnerId, ownerId)
                        .orderByDesc(CheckSession::getId)
                        .last("limit 100"))
                .stream().map(this::toSummary).toList();
    }

    public Dtos.SessionDetail detail(Long id) {
        Long ownerId = requireOwner();
        CheckSession session = sessionMapper.selectById(id);
        if (session == null || !ownerId.equals(session.getOwnerId())) {
            throw new BizException(404, "核对会话不存在: " + id);
        }
        Dtos.MatrixView payload = readCache(id);
        if (payload == null) {
            try {
                payload = objectMapper.readValue(session.getPayloadJson(), Dtos.MatrixView.class);
            } catch (Exception e) {
                throw new BizException("会话快照解析失败，数据可能已损坏: " + id);
            }
            writeCache(session);
        }
        return new Dtos.SessionDetail(toSummary(session), payload);
    }

    private String defaultTitle(String version, List<Label> labels) {
        return labels.size() == 1
                ? version + " 版 · 单标签核对 " + labels.get(0).getLabelNo()
                : version + " 版 · 全量核对";
    }

    private Dtos.SessionSummary toSummary(CheckSession s) {
        return new Dtos.SessionSummary(s.getId(), s.getStandardVersion(), s.getTriggerType(), s.getTitle(),
                n(s.getLabelCount()), n(s.getIssueCount()), n(s.getPassed()), n(s.getMismatch()),
                n(s.getNeedVerify()), n(s.getInsufficient()), n(s.getInternalIssues()),
                n(s.getPackagingPending()),
                s.getCreatedAt() == null ? null : s.getCreatedAt().format(TS));
    }

    private int n(Integer value) {
        return value == null ? 0 : value;
    }

    private Long requireOwner() {
        Long ownerId = UserContext.userIdOrNull();
        if (ownerId == null) {
            throw new BizException(401, "未登录");
        }
        return ownerId;
    }

    private void writeCache(CheckSession session) {
        try {
            redis.opsForValue().set(CACHE_PREFIX + session.getId(), session.getPayloadJson(),
                    Duration.ofMinutes(cacheMinutes));
        } catch (Exception e) {
            log.warn("会话详情写缓存失败，回源数据库即可: {}", e.getMessage());
        }
    }

    private Dtos.MatrixView readCache(Long id) {
        try {
            String json = redis.opsForValue().get(CACHE_PREFIX + id);
            return json == null ? null : objectMapper.readValue(json, Dtos.MatrixView.class);
        } catch (Exception e) {
            log.warn("会话详情读缓存失败，回源数据库: {}", e.getMessage());
            return null;
        }
    }
}
