package com.mes.interfaces.api.test;

import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.AppTypesettingService.GangedFormeTask;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.application.dto.req.typesetting.GangedFormeInput;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.service.OrderInfoService;
import com.mes.interfaces.api.test.RemainderBoardGangingPlanner.Board;
import com.mes.interfaces.api.test.RemainderBoardGangingPlanner.Combination;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;
import java.util.UUID;

import static com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult.NORMALIZED_BOARD_HEIGHTS_MM;

@Slf4j
@Service
@RequiredArgsConstructor
public class RemainderBoardGangingService {
    private final TypesettingResultService results;
    private final OrderInfoService orders;
    private final JsonMapper jsonMapper;
    private final OssTagUploadService ossUploads;
    private final AppTypesettingService appTypesettingService;

    Preview prepare(String manufacturerMetaId, Date startTime, Date endTime) {
        List<TypesettingResult> pending = results.findPendingRemainderBoards(manufacturerMetaId, startTime, endTime);
        Map<String, Date> orderTimes = loadOrderTimes(manufacturerMetaId, pending);
        List<Board> boards = new ArrayList<>();
        List<UnmatchedBoard> unmatched = new ArrayList<>();
        for (TypesettingResult result : pending) {
            String materialId = result.getMaterialConfig() == null ? null : result.getMaterialConfig().getMaterialId();
            TypesettingResultElement element = result.getElement();
            if (StringUtils.isBlank(materialId) || element == null || StringUtils.isBlank(element.getNestedSvg())
                    || !positive(element.getWidth()) || !positive(element.getHeight())) {
                unmatched.add(new UnmatchedBoard(result.getId(), result.getOrderId(), "缺少材料、SVG 或有效尺寸"));
                continue;
            }
            Date orderTime = orderTimes.getOrDefault(result.getOrderId(), result.getCreateTime());
            boards.add(new Board(result.getId(), result.getOrderId(), orderTime, result.getCreateTime(),
                    Boolean.TRUE.equals(result.getSingleBoard()), materialType(result), materialId.trim(),
                    element.getWidth(), element.getHeight(), element.getNestedSvg()));
        }

        List<Combination> combinations = RemainderBoardGangingPlanner.plan(boards, NORMALIZED_BOARD_HEIGHTS_MM);
        Set<String> used = combinations.stream().flatMap(combination -> combination.boards().stream())
                .map(Board::id).collect(Collectors.toSet());
        for (Board board : boards) {
            if (!used.contains(board.id())) {
                String reason = board.singleBoard() ? "单板残版未匹配" : "没有同材料同宽且不超高的组合";
                unmatched.add(new UnmatchedBoard(board.id(), board.orderId(), reason));
            }
        }
        return new Preview(manufacturerMetaId, combinations, unmatched);
    }

    UploadResult uploadPreview(Preview preview, CompbusGangingService compbus) throws InterruptedException {
        String batchId = UUID.randomUUID().toString();
        String prefix = "test/remainder-ganging/" + batchId + "/";
        List<GangedBoard> groups = new ArrayList<>();
        List<FailedGroup> failures = new ArrayList<>();
        for (int index = 0; index < preview.combinations().size(); index++) {
            Combination combination = preview.combinations().get(index);
            List<Board> boards = combination.boards();
            List<SourceBoard> sources = boards.stream()
                    .map(board -> new SourceBoard(board.id(), board.orderId(), board.singleBoard(), board.heightMm()))
                    .toList();
            String file = prefix + "gang-up-" + (index + 1) + ".svg";
            String svgUrl;
            GangedSvgGeometry geometry;
            try {
                byte[] svg = compbus.gangUpVertically(boards.stream().map(Board::svgPath).toList(),
                        combination.sourceHeightMm());
                geometry = GangedSvgGeometry.read(svg, boards.stream().map(Board::id).toList());
                svgUrl = ossUploads.uploadFile(batchId, file, svg, "image/svg+xml");
            } catch (IOException | IllegalArgumentException | IllegalStateException ex) {
                log.warn("残版拼版预览生成或上传失败，manufacturerMetaId={}, sources={}",
                        preview.manufacturerMetaId(), sources, ex);
                failures.add(new FailedGroup(sources, combination.sourceHeightMm(), ex.getMessage()));
                continue;
            }
            GangedFormeTask formeTask = null;
            try {
                formeTask = appTypesettingService.submitGangedForme(preview.manufacturerMetaId(),
                        new GangedFormeInput(svgUrl, geometry.widthMm(), geometry.heightMm(), geometry.sections()));
            } catch (RuntimeException ex) {
                log.warn("拼版 SVG 已上传，印版任务入队失败，manufacturerMetaId={}, sources={}",
                        preview.manufacturerMetaId(), sources, ex);
                failures.add(new FailedGroup(sources, combination.sourceHeightMm(), "印版任务入队失败：" + ex.getMessage()));
            }
            Board anchor = boards.getFirst();
            groups.add(new GangedBoard(svgUrl, anchor.materialType(), anchor.materialId(), geometry.widthMm(),
                    combination.sourceHeightMm(), geometry.heightMm(),
                    BigDecimal.valueOf(combination.sourceHeightMm()).subtract(geometry.heightMm()), sources, formeTask));
        }
        byte[] manifest = jsonMapper.writeValueAsBytes(new Manifest(preview.manufacturerMetaId(), BigDecimal.ZERO,
                groups, preview.unmatched(), failures));
        String manifestUrl = ossUploads.uploadFile(batchId, prefix + "manifest.json", manifest, "application/json");
        return new UploadResult(manifestUrl, groups.stream().map(GangedBoard::svgUrl).toList(),
                groups.stream().map(GangedBoard::formeTask).filter(Objects::nonNull).toList());
    }

    public record UploadResult(String manifestUrl, List<String> svgUrls, List<GangedFormeTask> formeTasks) {
    }

    private Map<String, Date> loadOrderTimes(String manufacturerMetaId, List<TypesettingResult> pending) {
        Set<String> ids = pending.stream().map(TypesettingResult::getOrderId)
                .filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        Map<String, Date> times = new HashMap<>();
        if (ids.isEmpty()) {
            return times;
        }
        for (OrderInfo order : orders.findByOrderIds(ids)) {
            String factory = order.getManufacturerInfo() == null ? order.getManufacturerId()
                    : StringUtils.defaultIfBlank(order.getManufacturerInfo().getId(), order.getManufacturerId());
            if (order.getCreateTime() != null && (StringUtils.isBlank(factory) || manufacturerMetaId.equals(factory))) {
                times.merge(order.getOrderId(), order.getCreateTime(), BinaryOperator.minBy(Date::compareTo));
            }
        }
        return times;
    }

    private static String materialType(TypesettingResult result) {
        var type = result.getMaterialConfig().getMaterialType();
        return type == null ? StringUtils.trimToNull(result.getOriMaterialType()) : type.name();
    }

    private static boolean positive(BigDecimal dimension) {
        return dimension != null && dimension.signum() > 0;
    }

    record Preview(String manufacturerMetaId, List<Combination> combinations, List<UnmatchedBoard> unmatched) {
    }

    record UnmatchedBoard(String resultId, String orderId, String reason) {
    }

    private record SourceBoard(String resultId, String orderId, boolean singleBoard, BigDecimal heightMm) {
    }

    private record GangedBoard(String svgUrl, String materialType, String materialId, BigDecimal widthMm,
                               int sourceHeightMm, BigDecimal combinedHeightMm, BigDecimal remainingHeightMm,
                               List<SourceBoard> sources, GangedFormeTask formeTask) {
    }

    private record FailedGroup(List<SourceBoard> sources, int sourceHeightMm, String error) {
    }

    private record Manifest(String manufacturerMetaId, BigDecimal spacingMm, List<GangedBoard> groups,
                            List<UnmatchedBoard> unmatched, List<FailedGroup> failedGroups) {
    }
}
