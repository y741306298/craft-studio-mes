package com.mes.application.command.typesetting.layout;

import com.mes.application.command.typesetting.enums.TypesettingSourceType;
import com.mes.domain.manufacturer.productionPiece.entity.ProductionPiece;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingInfo;
import com.mes.domain.manufacturer.typesetting.service.TypesettingService;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

@Component
public class QrLayoutRedoResolver {

    /** 兼容手动构造的旧标签构建器，未提供查询服务时仍能识别当前印版的工件快照。 */
    static final QrLayoutRedoResolver SNAPSHOTS_ONLY = new QrLayoutRedoResolver(null, null);

    private final ProductionPieceService productionPieceService;
    private final TypesettingService typesettingService;

    @Autowired
    public QrLayoutRedoResolver(ProductionPieceService productionPieceService, TypesettingService typesettingService) {
        this.productionPieceService = productionPieceService;
        this.typesettingService = typesettingService;
    }

    public QrLayoutRedoResolver(ProductionPieceService productionPieceService) {
        this(productionPieceService, null);
    }

    /** 任意一层存在重做工件即标记整张印版。先检查快照，未命中时再按去重后的工件 ID 查询。 */
    public boolean hasRedoProductionPiece(TypesettingInfo info) {
        if (info == null) {
            return false;
        }
        Set<String> pieceIds = new HashSet<>();
        Deque<String> pending = new ArrayDeque<>();
        if (collectUntilRedo(info, pieceIds, pending)) {
            return true;
        }

        // 同一子印版可能被多个来源引用，也可能存在循环引用。
        Set<String> visited = new HashSet<>();
        visited.add(StringUtils.isNotBlank(info.getId()) ? info.getId() : info.getTypesettingId());
        while (typesettingService != null && !pending.isEmpty()) {
            String id = pending.removeFirst();
            if (!visited.add(id)) {
                continue;
            }
            TypesettingInfo child = typesettingService.findById(id);
            if (child == null) {
                // 兼容用排版号作为来源的历史记录，精确匹配以免误选相似排版号。
                child = typesettingService.findTypesettingByTypesettingIdAndTemplateCode(id, null);
            }
            if (child != null && collectUntilRedo(child, pieceIds, pending)) {
                return true;
            }
        }

        if (pieceIds.isEmpty() || productionPieceService == null) {
            return false;
        }
        if (pieceIds.size() == 1) {
            return isRedo(productionPieceService.findById(pieceIds.iterator().next()));
        }
        return productionPieceService.findByIds(pieceIds).values().stream().anyMatch(this::isRedo);
    }

    /** 发现重做快照时立即返回，否则收集需要查询的工件和子印版。 */
    private boolean collectUntilRedo(TypesettingInfo info, Set<String> pieceIds, Deque<String> pending) {
        if (info.getTypesettingCells() == null) {
            return false;
        }
        for (TypesettingSourceCell cell : info.getTypesettingCells()) {
            if (cell == null || StringUtils.isBlank(cell.getSourceId())) {
                continue;
            }
            if (TypesettingSourceType.PART.getCode().equals(cell.getSourceType())) {
                if (Boolean.TRUE.equals(cell.getIsRedo())) {
                    return true;
                }
                pieceIds.add(cell.getSourceId());
            } else if (TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
                pending.addLast(cell.getSourceId());
            }
        }
        return false;
    }

    private boolean isRedo(ProductionPiece piece) {
        return piece != null && Boolean.TRUE.equals(piece.getIsRedo());
    }
}
