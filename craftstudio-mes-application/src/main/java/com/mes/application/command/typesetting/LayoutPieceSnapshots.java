package com.mes.application.command.typesetting;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONReader;
import com.alibaba.fastjson2.JSONWriter;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.shared.graphics.GraphicsWorkflow;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** 只在排版受理与执行之间共享零件快照。回调使用的 layoutId 缓存有独立的生命周期。 */
@Slf4j
@Component
@RequiredArgsConstructor
class LayoutPieceSnapshots {
    private final RedisTemplate<String, Object> redis;
    private final ProductionPieceService pieces;

    private String key(GraphicsWorkflow job) {
        return "typesetting:pieces:v1:" + job.manufacturerMetaId() + ":" + job.id();
    }

    void save(GraphicsWorkflow job, List<ProductionPiece> selected) {
        if (selected.isEmpty()) return;
        try {
            Map<String, ProductionPiece> distinct = new LinkedHashMap<>();
            selected.forEach(piece -> distinct.putIfAbsent(piece.getId(), piece));
            String json = JSON.toJSONString(distinct.values(), JSONWriter.Feature.FieldBased);
            redis.opsForValue().set(key(job), json, 15, TimeUnit.MINUTES);
        } catch (RuntimeException e) {
            log.warn("toLayout 快照写入失败，执行时批量读取，taskId={} error={}", job.id(), e.getClass().getSimpleName());
        }
    }

    Map<String, ProductionPiece> load(GraphicsWorkflow job, Set<String> ids) {
        if (ids.isEmpty()) return Map.of();
        if (job == null) return pieces.findByIds(ids);

        Map<String, ProductionPiece> cached = read(job);
        if (!cached.keySet().equals(ids)) {
            log.info("toLayout snapshot=miss taskId={} count={}", job.id(), ids.size());
            return pieces.findByIds(ids);
        }
        // 占用操作会在同一条更新中写凭据、划转节点数量并将版本加一。
        // 从主库刷新这些可变字段，其他写入导致版本变化时仅重读变更的零件。
        Map<String, ProductionPiece> states = pieces.findLayoutReservationStates(ids, job.id());
        Set<String> changed = new HashSet<>();
        for (String id : ids) {
            ProductionPiece state = states.get(id);
            ProductionPiece piece = cached.get(id);
            if (state == null || !Objects.equals(job.manufacturerMetaId(), state.getManufacturerId())) {
                throw new IllegalStateException("排版零件不存在或工厂已变化：" + id);
            }
            long revision = piece.getPackagingRevision() == null ? 0L : piece.getPackagingRevision();
            if (!Objects.equals(state.getPackagingRevision(), revision + 1)) {
                changed.add(id);
                cached.remove(id);
                continue;
            }
            piece.setPackagingRevision(state.getPackagingRevision());
            piece.setLayoutReservations(state.getLayoutReservations());
            piece.setProcedureFlow(state.getProcedureFlow());
        }
        if (!changed.isEmpty()) cached.putAll(pieces.findByIds(changed));
        log.info("toLayout snapshot=hit taskId={} count={} refreshed={}", job.id(), ids.size(), changed.size());
        return cached;
    }

    private Map<String, ProductionPiece> read(GraphicsWorkflow job) {
        try {
            if (redis.opsForValue().get(key(job)) instanceof String json) {
                Map<String, ProductionPiece> result = new HashMap<>();
                for (ProductionPiece piece : JSON.parseArray(json, ProductionPiece.class, JSONReader.Feature.FieldBased)) {
                    if (!Objects.equals(job.manufacturerMetaId(), piece.getManufacturerId())) return Map.of();
                    result.put(piece.getId(), piece);
                }
                return result;
            }
        } catch (RuntimeException e) {
            log.warn("toLayout 快照读取失败，改用批量查询，taskId={} error={}", job.id(), e.getClass().getSimpleName());
        }
        return Map.of();
    }

    void clear(GraphicsWorkflow job) {
        try {
            redis.delete(key(job));
        } catch (RuntimeException e) {
            log.warn("toLayout 快照删除失败，等待 TTL 清理，taskId={}", job.id(), e);
        }
    }
}
