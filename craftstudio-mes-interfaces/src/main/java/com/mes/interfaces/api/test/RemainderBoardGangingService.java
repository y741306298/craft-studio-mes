package com.mes.interfaces.api.test;

import com.mes.application.command.graphics.GraphicsWorkflowException;
import com.mes.application.command.typesetting.AppTypesettingService;
import com.mes.application.command.typesetting.AppTypesettingService.GangedFormeTask;
import com.mes.application.command.typesetting.QuantityGangingPlan;
import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.application.dto.req.typesetting.GangedFormeInput;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.service.TypesettingResultService;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.mes.domain.order.enums.OrderStatus;
import com.mes.domain.order.orderInfo.entity.OrderInfo;
import com.mes.domain.order.orderInfo.entity.OrderItem;
import com.mes.domain.order.orderInfo.repository.OrderItemRepository;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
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
    private final OrderItemRepository orderItems;

    public record QuantityResult(String typesettingResultId, int totalQuantity, int capacity, int sheetQuantity,
                                 int directQuantity, String sheetRecordId, String directRecordId, String graphicsTaskId) {
    }

    /** 同一 SVG 仅拼一次。整批共用一种版式，最后一张也按整版印刷。 */
    public QuantityResult gangUpByQuantity(String id, int totalQuantity, BigDecimal targetWidth,
                                           int targetHeight, String authenticatedFactory,
                                           CompbusGangingService compbus) throws InterruptedException {
        if (StringUtils.isBlank(id) || totalQuantity <= 0) {
            throw new IllegalArgumentException("请指定排版结果 ID 和正整数总数量");
        }
        TypesettingResult source = results.findQuantityGangingSource(id.trim(), authenticatedFactory);
        String factory = source.getManufacturerMetaId();
        String orderId = source.getOrderId();
        String reason = itemSkipReason(orderItems.findLayoutItems(factory, Set.of(orderId)));
        if (reason != null || !loadOrderTimes(factory, List.of(source), true).containsKey(orderId)) {
            throw new IllegalArgumentException(reason == null ? "未查到本厂有效订单" : reason);
        }
        var element = source.getElement();
        if (source.getMaterialConfig() == null || StringUtils.isBlank(source.getMaterialConfig().getMaterialId())
                || element == null || StringUtils.isBlank(element.getNestedSvg()) || !positive(element.getWidth())) {
            throw new IllegalArgumentException("来源残版缺少材料、正面 SVG 或有效宽度");
        }
        if (!positive(targetWidth) || targetWidth.compareTo(element.getWidth()) != 0) {
            throw new IllegalArgumentException("纵向拼版目标宽度必须与原图宽度一致");
        }
        var plan = QuantityGangingPlan.of(element.getHeight(), totalQuantity, targetHeight);
        GangedFormeInput input;
        if (plan.capacity() > 1) {
            if (compbus == null) {
                throw new GraphicsWorkflowException(503, "未启用残版拼版服务");
            }
            Board board = toBoard(source, source.getCreateTime());
            String batchId = UUID.randomUUID().toString();
            try {
                input = uploadGangedSvg(compbus, Collections.nCopies(plan.capacity(), board),
                        targetHeight, batchId, "normalized-layout/remainder-ganging/" + batchId + "/gang-up-1");
            } catch (IOException ex) {
                throw new GraphicsWorkflowException(502, "拼版 SVG 生成失败：" + ex.getMessage());
            }
            BigDecimal stackedHeight = element.getHeight().multiply(BigDecimal.valueOf(plan.capacity()));
            if (input.getWidthMm().compareTo(targetWidth) != 0
                    || input.getHeightMm().compareTo(stackedHeight) != 0) {
                throw new IllegalArgumentException("拼版画布与预期叠加尺寸不一致");
            }
        } else {
            input = new GangedFormeInput(element.getNestedSvg(), element.getWidth(), element.getHeight(),
                    List.of(new GangedFormeInput.Section(source.getId(), source.getId(), BigDecimal.ZERO, element.getHeight())));
        }
        if (source.getStatus() != TypesettingResultStatus.PENDING_GANGING) {
            String copyId = PrintSource.REPRINT_PREFIX + UUID.randomUUID();
            input.setTemplateResultId(source.getId());
            input.getSections().forEach(section -> section.setSourceResultId(copyId));
            if (input.getMirrorSections() != null) {
                input.getMirrorSections().forEach(section -> section.setSourceResultId(copyId));
            }
        }
        input.setTotalQuantity(totalQuantity);
        input.setTargetHeightMm(targetHeight);
        var task = appTypesettingService.submitGangedForme(factory, input);
        return new QuantityResult(source.getId(), totalQuantity, plan.capacity(), plan.sheetQuantity(),
                0, task.recordId(), null, task.graphicsTaskId());
    }

    /** 正式入口只拼整单工艺匹配的残版。保留未匹配的来源板供后续批次重试。 */
    public UploadResult gangUpEligible(String factory, Date start, Date end, CompbusGangingService compbus)
            throws InterruptedException {
        return gangUpEligible(factory, start, end, compbus, null);
    }

    public UploadResult gangUpBatch(String factory, Date cutoff, CompbusGangingService compbus)
            throws InterruptedException {
        return gangUpEligible(factory, new Date(0), cutoff, compbus, cutoff);
    }

    private UploadResult gangUpEligible(String factory, Date start, Date end, CompbusGangingService compbus,
                                        Date batchCutoff) throws InterruptedException {
        List<TypesettingResult> pending = results.findPendingRemainderBoards(factory, start, end);
        Set<String> ids = pending.stream().map(TypesettingResult::getOrderId)
                .filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        Map<String, List<OrderItem>> itemsByOrder = ids.isEmpty() ? Map.of()
                : orderItems.findLayoutItems(factory, ids).stream().collect(Collectors.groupingBy(OrderItem::getOrderId));
        List<TypesettingResult> eligible = new ArrayList<>();
        for (TypesettingResult board : pending) {
            String reason = StringUtils.isBlank(board.getOrderId()) ? "缺少订单号"
                    : itemSkipReason(itemsByOrder.get(board.getOrderId()));
            if (reason == null) {
                eligible.add(board);
            } else {
                logDecision(factory, board, batchCutoff, "跳过", reason);
            }
        }
        Preview preview = prepare(factory, eligible, true, batchCutoff);
        int matched = preview.combinations().stream().mapToInt(c -> c.boards().size()).sum();
        log.info("规范化残版拼版，manufacturerMetaId={}, pending={}, combinations={}, direct={}, unmatched={}, skipped={}, mode={}",
                factory, pending.size(), preview.combinations().size(), preview.direct().size(), preview.unmatched().size(),
                pending.size() - matched - preview.direct().size() - preview.unmatched().size(),
                batchCutoff == null ? "手动" : "定时");
        List<GangedFormeTask> tasks = new ArrayList<>();
        for (Board board : preview.direct()) {
            try {
                var task = appTypesettingService.submitDirectForme(factory, board.id(), board.svgPath());
                tasks.add(task);
                log.info("残版制版任务已入队，manufacturerMetaId={}, sourceId={}, resultId={}, graphicsTaskId={}",
                        factory, board.id(), task.recordId(), task.graphicsTaskId());
            } catch (RuntimeException ex) {
                log.warn("残版直接制版入队失败，manufacturerMetaId={}, sourceId={}", factory, board.id(), ex);
            }
        }
        if (preview.combinations().isEmpty() || compbus == null) {
            if (!preview.combinations().isEmpty()) {
                log.warn("未配置 mes.compbus.python，跳过已匹配的拼版组合，manufacturerMetaId={}", factory);
            }
            return new UploadResult(null, List.of(), tasks);
        }
        var combined = upload(preview, compbus, "normalized-layout/remainder-ganging/");
        tasks.addAll(combined.formeTasks());
        return new UploadResult(combined.manifestUrl(), combined.svgUrls(), tasks);
    }

    private static String itemSkipReason(List<OrderItem> items) {
        if (items == null || items.isEmpty()) {
            return "未查到本厂订单项";
        }
        for (OrderItem item : items) {
            if (item.getStatus() != OrderStatus.IN_PRODUCTION) {
                return "订单项不在生产中";
            }
            if (!item.hasFlatbedIndoorPhotoProcess()) {
                return "订单项工艺不符合拼版条件";
            }
        }
        return null;
    }

    private static void logDecision(String factory, TypesettingResult board, Date cutoff, String decision,
                                    String reason) {
        if (cutoff == null) {
            return; // 测试预览和手动补提的结束时间不能用作实际等待时间。
        }
        Date since = board.getPendingGangingSince() != null ? board.getPendingGangingSince() : board.getCreateTime();
        Long waitMinutes = since == null ? null : Duration.between(since.toInstant(), cutoff.toInstant()).toMinutes();
        var element = board.getElement();
        BigDecimal width = element == null ? null : element.getWidth();
        log.info("残版选板，manufacturerMetaId={}, resultId={}, orderId={}, since={}, cutoff={}, waitMinutes={}, "
                        + "widthMm={}, heightMm={}, decision={}, reason={}",
                factory, board.getId(), board.getOrderId(), since == null ? null : since.toInstant(), cutoff.toInstant(),
                waitMinutes, width, element == null ? null : element.getHeight(), decision, reason);
    }

    Preview prepare(String manufacturerMetaId, Date startTime, Date endTime) {
        return prepare(manufacturerMetaId, results.findPendingRemainderBoards(manufacturerMetaId, startTime, endTime), false, null);
    }

    private Preview prepare(String manufacturerMetaId, List<TypesettingResult> pending, boolean requireActiveOrder,
                            Date batchCutoff) {
        Map<String, Date> orderTimes = loadOrderTimes(manufacturerMetaId, pending, requireActiveOrder);
        List<Board> boards = new ArrayList<>();
        Map<String, TypesettingResult> sources = new HashMap<>();
        List<UnmatchedBoard> unmatched = new ArrayList<>();
        for (TypesettingResult result : pending) {
            if (requireActiveOrder && !orderTimes.containsKey(result.getOrderId())) {
                logDecision(manufacturerMetaId, result, batchCutoff, "跳过", "未查到本厂有效订单");
                continue;
            }
            String materialId = result.getMaterialConfig() == null ? null : result.getMaterialConfig().getMaterialId();
            TypesettingResultElement element = result.getElement();
            if (StringUtils.isBlank(materialId) || element == null || StringUtils.isBlank(element.getNestedSvg())
                    || !positive(element.getWidth()) || !positive(element.getHeight())) {
                String reason = StringUtils.isBlank(materialId) ? "缺少材料 ID"
                        : element == null || StringUtils.isBlank(element.getNestedSvg()) ? "缺少正面 SVG" : "宽高无效";
                unmatched.add(new UnmatchedBoard(result.getId(), result.getOrderId(), reason));
                logDecision(manufacturerMetaId, result, batchCutoff, "未匹配", reason);
                continue;
            }
            sources.put(result.getId(), result);
            Date orderTime = orderTimes.get(result.getOrderId());
            if (orderTime == null) {
                orderTime = result.getCreateTime();
            }
            boards.add(toBoard(result, orderTime));
        }

        List<Combination> combinations = RemainderBoardGangingPlanner.plan(boards, NORMALIZED_BOARD_HEIGHTS_MM);
        for (Combination combination : combinations) {
            for (Board board : combination.boards()) {
                TypesettingResult source = sources.remove(board.id());
                logDecision(manufacturerMetaId, source, batchCutoff, "正常拼版", "已匹配同材料同宽残版");
            }
        }
        List<Board> direct = new ArrayList<>();
        for (Board board : boards) {
            TypesettingResult source = sources.get(board.id());
            if (source == null) {
                continue;
            }
            if (TypesettingResult.readyForDirectForme(board.heightMm(), source.getPendingGangingSince(),
                    source.getCreateTime(), batchCutoff)) {
                direct.add(board);
                logDecision(manufacturerMetaId, source, batchCutoff, "直接制版", "正常拼版未匹配且等待已满2分钟");
            } else {
                unmatched.add(new UnmatchedBoard(board.id(), board.orderId(), "没有同材料同宽且不超高的组合"));
                if (batchCutoff != null) {
                    String reason = "未找到正常组合，等待不足2分钟";
                    if (source.getPendingGangingSince() == null && source.getCreateTime() == null) {
                        reason = "缺少待拼时间和创建时间";
                    } else if (NORMALIZED_BOARD_HEIGHTS_MM.stream()
                            .noneMatch(h -> BigDecimal.valueOf(h).compareTo(board.heightMm()) >= 0)) {
                        reason = "高度超过最大标准满版，不自动制版";
                    }
                    logDecision(manufacturerMetaId, source, batchCutoff, "未匹配", reason);
                }
            }
        }
        return new Preview(manufacturerMetaId, combinations, unmatched, direct);
    }

    UploadResult uploadPreview(Preview preview, CompbusGangingService compbus) throws InterruptedException {
        return upload(preview, compbus, "test/remainder-ganging/");
    }

    private GangedFormeInput uploadGangedSvg(CompbusGangingService compbus, List<Board> boards, int maxHeight,
                                               String batchId, String fileBase) throws IOException, InterruptedException {
        List<String> ids = boards.stream().map(Board::id).toList();
        byte[] svg = compbus.gangUpVertically(boards.stream().map(Board::svgPath).toList(), maxHeight);
        var geometry = GangedSvgGeometry.read(svg, ids);
        String mirrorUrl = null;
        GangedSvgGeometry mirrorGeometry = null;
        if (boards.stream().anyMatch(Board::hasMirror)) {
            byte[] mirror = compbus.gangUpMirrorVertically(boards, maxHeight);
            mirrorGeometry = GangedSvgGeometry.read(mirror, ids);
            geometry.requireAligned(mirrorGeometry);
            mirrorUrl = ossUploads.uploadFile(batchId, fileBase + "-Mirror.svg", mirror, "image/svg+xml");
            if (StringUtils.isBlank(mirrorUrl)) {
                throw new IllegalStateException("反面拼版 SVG 上传失败");
            }
        }
        String svgUrl = ossUploads.uploadFile(batchId, fileBase + ".svg", svg, "image/svg+xml");
        if (StringUtils.isBlank(svgUrl)) {
            throw new IllegalStateException("正面拼版 SVG 上传失败");
        }
        return new GangedFormeInput(svgUrl, geometry.widthMm(), geometry.heightMm(), geometry.sections(),
                mirrorUrl, mirrorGeometry == null ? null : mirrorGeometry.sections());
    }

    private UploadResult upload(Preview preview, CompbusGangingService compbus, String root) throws InterruptedException {
        String batchId = UUID.randomUUID().toString();
        String prefix = root + batchId + "/";
        List<GangedBoard> groups = new ArrayList<>();
        List<FailedGroup> failures = new ArrayList<>();
        for (int index = 0; index < preview.combinations().size(); index++) {
            Combination combination = preview.combinations().get(index);
            List<Board> boards = combination.boards();
            List<SourceBoard> sources = boards.stream()
                    .map(board -> new SourceBoard(board.id(), board.orderId(), board.singleBoard(), board.heightMm()))
                    .toList();
            GangedFormeInput input;
            try {
                input = uploadGangedSvg(compbus, boards, combination.sourceHeightMm(), batchId,
                        prefix + "gang-up-" + (index + 1));
            } catch (IOException | IllegalArgumentException | IllegalStateException ex) {
                log.warn("残版拼版预览生成或上传失败，manufacturerMetaId={}, sources={}",
                        preview.manufacturerMetaId(), sources, ex);
                failures.add(new FailedGroup(sources, combination.sourceHeightMm(), ex.getMessage()));
                continue;
            }
            GangedFormeTask formeTask = null;
            try {
                formeTask = appTypesettingService.submitGangedForme(preview.manufacturerMetaId(), input);
            } catch (RuntimeException ex) {
                log.warn("拼版 SVG 已上传，印版任务入队失败，manufacturerMetaId={}, sources={}",
                        preview.manufacturerMetaId(), sources, ex);
                failures.add(new FailedGroup(sources, combination.sourceHeightMm(), "印版任务入队失败：" + ex.getMessage()));
            }
            if (formeTask != null) {
                log.info("残版制版任务已入队，manufacturerMetaId={}, sourceIds={}, resultId={}, graphicsTaskId={}",
                        preview.manufacturerMetaId(), boards.stream().map(Board::id).toList(),
                        formeTask.recordId(), formeTask.graphicsTaskId());
            }
            Board anchor = boards.getFirst();
            groups.add(new GangedBoard(input.getSvgUrl(), input.getMirrorSvgUrl(), anchor.materialType(), anchor.materialId(),
                    input.getWidthMm(), combination.sourceHeightMm(), input.getHeightMm(),
                    BigDecimal.valueOf(combination.sourceHeightMm()).subtract(input.getHeightMm()), sources, formeTask));
        }
        byte[] manifest = jsonMapper.writeValueAsBytes(new Manifest(preview.manufacturerMetaId(), BigDecimal.ZERO,
                groups, preview.unmatched(), failures));
        String manifestUrl = ossUploads.uploadFile(batchId, prefix + "manifest.json", manifest, "application/json");
        return new UploadResult(manifestUrl, groups.stream()
                .flatMap(group -> java.util.stream.Stream.of(group.svgUrl(), group.mirrorSvgUrl()))
                .filter(Objects::nonNull).toList(),
                groups.stream().map(GangedBoard::formeTask).filter(Objects::nonNull).toList());
    }

    public record UploadResult(String manifestUrl, List<String> svgUrls, List<GangedFormeTask> formeTasks) {
    }

    private Map<String, Date> loadOrderTimes(String manufacturerMetaId, List<TypesettingResult> pending,
                                              boolean requireActiveOrder) {
        Set<String> ids = pending.stream().map(TypesettingResult::getOrderId)
                .filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        Map<String, Date> times = new HashMap<>();
        if (ids.isEmpty()) {
            return times;
        }
        for (OrderInfo order : orders.findByOrderIds(ids)) {
            String factory = order.getManufacturerInfo() == null ? order.getManufacturerId()
                    : StringUtils.defaultIfBlank(order.getManufacturerInfo().getId(), order.getManufacturerId());
            if (requireActiveOrder && (!manufacturerMetaId.equals(factory) || order.getStatus() == OrderStatus.RETURNED
                    || order.getStatus() == OrderStatus.PACKAGED || order.getStatus() == OrderStatus.FAILED)) {
                continue;
            }
            if (order.getCreateTime() != null && (StringUtils.isBlank(factory) || manufacturerMetaId.equals(factory))) {
                times.merge(order.getOrderId(), order.getCreateTime(), BinaryOperator.minBy(Date::compareTo));
            } else if (requireActiveOrder) {
                times.putIfAbsent(order.getOrderId(), null);
            }
        }
        return times;
    }

    private static Board toBoard(TypesettingResult result, Date orderTime) {
        var element = result.getElement();
        return new Board(result.getId(), result.getOrderId(), orderTime, result.getCreateTime(),
                Boolean.TRUE.equals(result.getSingleBoard()), materialType(result), result.getMaterialConfig().getMaterialId().trim(),
                element.getWidth(), element.getHeight(), element.getNestedSvg(), element.getNestedMirrorSvg());
    }

    private static String materialType(TypesettingResult result) {
        var type = result.getMaterialConfig().getMaterialType();
        return type == null ? StringUtils.trimToNull(result.getOriMaterialType()) : type.name();
    }

    private static boolean positive(BigDecimal dimension) {
        return dimension != null && dimension.signum() > 0;
    }

    record Preview(String manufacturerMetaId, List<Combination> combinations, List<UnmatchedBoard> unmatched, List<Board> direct) {
    }

    record UnmatchedBoard(String resultId, String orderId, String reason) {
    }

    private record SourceBoard(String resultId, String orderId, boolean singleBoard, BigDecimal heightMm) {
    }

    private record GangedBoard(String svgUrl, String mirrorSvgUrl, String materialType, String materialId, BigDecimal widthMm,
                               int sourceHeightMm, BigDecimal combinedHeightMm, BigDecimal remainingHeightMm,
                               List<SourceBoard> sources, GangedFormeTask formeTask) {
    }

    private record FailedGroup(List<SourceBoard> sources, int sourceHeightMm, String error) {
    }

    private record Manifest(String manufacturerMetaId, BigDecimal spacingMm, List<GangedBoard> groups,
                            List<UnmatchedBoard> unmatched, List<FailedGroup> failedGroups) {
    }
}
