package com.mes.application.command.printingPlate;

import com.mes.application.command.printingPlate.vo.PrintingPlateListItemVO;
import com.mes.application.command.typesetting.enums.TypesettingSourceType;
import com.mes.application.dto.req.printingPlate.PrintingPlateGroupRequest;
import com.mes.application.dto.req.printingPlate.PrintingPlateListRequest;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.printingPlate.vo.PrintCompletion;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateGroup;
import com.mes.domain.manufacturer.productionPiece.service.ProductionPieceService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskType;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.repository.TypesettingResultRepository;
import com.mes.domain.manufacturer.typesettingResult.vo.GangedFormeSection;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import com.piliofpala.craftstudio.shared.domain.base.repository.PagedResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AppPrintingPlateService {
    private static final Duration DEFAULT_LIST_RANGE = Duration.ofDays(3);

    private final PrintingPlateRepository plates;
    private final ProductionPieceService productionPieces;
    private final TypesettingResultRepository layouts;
    private final PrintTaskFactory printTaskFactory;
    private final TypesettingPrintTaskRepository printTasks;

    public PagedResult<PrintingPlateListItemVO> list(PrintingPlateListRequest request, String authenticatedManufacturerId) {
        String manufacturerId = manufacturer(request.manufacturerMetaId(), authenticatedManufacturerId);
        int current = request.current() == null ? 1 : request.current();
        int size = request.size() == null ? 20 : request.size();
        if (current < 1 || size < 1 || size > 100) {
            throw new IllegalArgumentException("页码必须大于 0，每页数量必须在 1 到 100 之间");
        }
        if (request.startTime() != null && request.endTime() != null && request.startTime().after(request.endTime())) {
            throw new IllegalArgumentException("开始时间不能晚于结束时间");
        }
        Map<String, Object> filters = new HashMap<>();
        filters.put("manufacturerMetaId", manufacturerId);
        if (StringUtils.isNotBlank(request.status())) {
            PrintingPlateStatus status = PrintingPlateStatus.getByCode(request.status().trim());
            if (status == null) {
                throw new IllegalArgumentException("印版状态无效");
            }
            filters.put("status", status.getCode());
        }
        if (StringUtils.isNotBlank(request.groupId())) {
            filters.put("groupId", request.groupId().trim());
        }
        if (StringUtils.isNotBlank(request.orderId())) {
            filters.put("orderId", request.orderId().trim());
        }
        // 精确查组、查订单保留历史记录。显式给出任一时间边界时不补另一端。
        Date start = request.startTime();
        Date end = request.endTime();
        if (start == null && end == null && !filters.containsKey("groupId") && !filters.containsKey("orderId")) {
            Instant now = Instant.now();
            start = Date.from(now.minus(DEFAULT_LIST_RANGE));
            end = Date.from(now);
        }
        if (start != null) {
            filters.put("createTime_gte", start);
        }
        if (end != null) {
            filters.put("createTime_lte", end);
        }
        long total = plates.filterTotal(filters);
        List<PrintingPlate> page = (long) (current - 1) * size >= total
                ? List.of() : plates.findPage(filters, current, size);
        if (page.isEmpty()) {
            return new PagedResult<>(List.of(), total, size, current);
        }
        Map<String, TypesettingResult> byId = layouts.findForPlateList(manufacturerId,
                page.stream().map(PrintingPlate::getId).toList());
        List<PrintingPlateListItemVO> items = page.stream()
                .map(plate -> PrintingPlateListItemVO.from(plate, byId.get(plate.getId())))
                .toList();
        return new PagedResult<>(items, total, size, current);
    }

    public PrintingPlateGroup group(PrintingPlateGroupRequest request, String authenticatedManufacturerId) {
        String manufacturerId = manufacturer(request.manufacturerMetaId(), authenticatedManufacturerId);
        PrintingPlateGroup group = PrintingPlateGroup.create(request.plateIds());
        // 手工分组也不能绕过正反面配对。保留用户指定的正面顺序。
        var selected = layouts.findForPlateList(manufacturerId, group.plateIds());
        Set<String> ids = new HashSet<>(group.plateIds());
        List<String> ordered = new ArrayList<>();
        for (String id : group.plateIds()) {
            TypesettingResult board = selected.get(id);
            if (board == null || !TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode().equals(board.getLayoutMode())) {
                ordered.add(id);
            } else if (PrintSource.isMirror(id, null)) {
                if (!ids.contains(PrintSource.frontId(id)) || !hasMirror(selected.get(PrintSource.frontId(id)))) {
                    throw new IllegalArgumentException("反面印版必须和正面一起分组：" + id);
                }
            } else {
                if (hasMirror(board) && !ids.contains(PrintSource.mirrorId(id))) {
                    throw new IllegalArgumentException("双面印版必须同时选择正反面：" + id);
                }
                ordered.addAll(sideIds(id, hasMirror(board)));
            }
        }
        if (ordered.size() != ids.size() || !new HashSet<>(ordered).equals(ids)) {
            throw new IllegalArgumentException("正反面印版配对不完整");
        }
        List<String> pairs = pairedSides(ordered);
        if (!pairs.isEmpty() && !layouts.allCompleted(manufacturerId, pairs)) {
            throw new IllegalArgumentException("正反两面制版完成后才能分组");
        }
        group = new PrintingPlateGroup(group.groupId(), List.copyOf(ordered));
        if (!plates.assignGroup(manufacturerId, group)) {
            throw new IllegalArgumentException("只能选择本厂未分组的待分组、已生成或待打印印版，请刷新后重试");
        }
        return group;
    }

    public List<TypesettingDownloadTaskData> claimGroupTasks(String groupId, String manufacturerId,
                                                              TypesettingPrintTaskType type) {
        return groupDownloads(groupId, manufacturerId, type, true);
    }

    public List<TypesettingDownloadTaskData> downloadGroupTasks(String groupId, String manufacturerId,
                                                                 TypesettingPrintTaskType type) {
        return groupDownloads(groupId, manufacturerId, type, false);
    }

    private List<TypesettingDownloadTaskData> groupDownloads(String groupId, String manufacturerId,
                                                              TypesettingPrintTaskType type, boolean claim) {
        if (StringUtils.isBlank(groupId)) {
            throw new IllegalArgumentException("groupId 不能为空");
        }
        if (StringUtils.isBlank(manufacturerId)) {
            throw new IllegalArgumentException("请使用已绑定工厂的登录令牌");
        }
        List<String> plateIds = plates.findGroupPlateIds(manufacturerId, groupId.trim());
        if (plateIds.isEmpty()) {
            return List.of();
        }
        List<TypesettingPrintTask> tasks = claim ? printTasks.claimForPlates(manufacturerId, plateIds, type)
                : printTasks.findForPlates(manufacturerId, plateIds, type);
        // 同批印版共用 typesettingInfoId，按印版主键关联，并保留组内顺序。
        Map<String, List<TypesettingPrintTask>> byPlate = tasks.stream()
                .collect(Collectors.groupingBy(TypesettingPrintTask::getTypesettingCode));
        List<TypesettingDownloadTaskData> downloads = new ArrayList<>();
        for (String id : plateIds) {
            if (!byPlate.containsKey(id)) {
                continue;
            }
            Set<String> images = new LinkedHashSet<>();
            Set<String> jsons = new LinkedHashSet<>();
            Set<String> plts = new LinkedHashSet<>();
            for (TypesettingPrintTask task : byPlate.get(id)) {
                TypesettingDownloadTaskData data = task.getData();
                if (type == TypesettingPrintTaskType.PLT) {
                    addFiles(plts, data.getPlts());
                } else {
                    addFiles(images, data.getImamges());
                    addFiles(images, data.getMarks());
                    addFiles(jsons, data.getJsons());
                }
            }
            if (!images.isEmpty() || !jsons.isEmpty() || !plts.isEmpty()) {
                TypesettingDownloadTaskData item = new TypesettingDownloadTaskData();
                item.setId(id);
                item.setImamges(List.copyOf(images));
                item.setJsons(List.copyOf(jsons));
                item.setPlts(List.copyOf(plts));
                downloads.add(item);
            }
        }
        return downloads;
    }

    private void addFiles(Set<String> target, List<String> files) {
        if (files != null) {
            files.stream().filter(StringUtils::isNotBlank).forEach(target::add);
        }
    }

    /** 拼版制版回调和晚到的满版回调均可触发同一组。 */
    public void groupAfterNormalizedForme(TypesettingResultInfo finished) {
        String factory = finished.getManufacturerMetaId();
        List<String> quantityGroup = finished.getQuantityGroupPlateIds();
        if (quantityGroup != null && !quantityGroup.isEmpty()) {
            // 每面独立落库，尾版或反面尚未回调时也保留已生成的文件任务。
            stageQuantityTasks(factory, finished.getId());
            // 按量拼版仅按此次任务的成员分组，先到的余数、满版或任一反面都不能单独下发。
            if (!layouts.allCompleted(factory, quantityGroup)) {
                return;
            }
            groupForPrinting(factory, "normalized-quantity:" + quantityGroup.getFirst(), quantityGroup, null, true);
            // 同一订单原本等待此残版的普通满版也需要重新检查，不能一直停留在等待状态。
            if (!PrintSource.isReprint(finished.getId())) groupWaitingFullBoards(factory, finished.getOrderId());
            return;
        }
        if (PrintSource.isMirror(finished.getId(), null)) {
            TypesettingResult front = layouts.findById(PrintSource.frontId(finished.getId()));
            if (!hasMirror(front) || !factory.equals(front.getManufacturerMetaId())
                    || front.getStatus() != TypesettingResultStatus.COMPLETED) {
                return;
            }
            groupFront(factory, front.getId(), front.getOrderId(), front.getBoardType(), front.getSingleBoard(),
                    front.getGangedSections(), true);
            return;
        }
        groupFront(factory, finished.getId(), finished.getOrderId(), finished.getBoardType(), finished.getSingleBoard(),
                finished.getGangedSections(), finished.getElement() != null
                        && StringUtils.isNotBlank(finished.getElement().getNestedMirrorSvg()));
    }

    private static boolean hasMirror(TypesettingResult front) {
        return front != null && front.getElement() != null && StringUtils.isNotBlank(front.getElement().getNestedMirrorSvg());
    }

    private static List<String> sideIds(String id, boolean mirrored) {
        return mirrored ? List.of(id, PrintSource.mirrorId(id)) : List.of(id);
    }

    private static List<String> pairedSides(List<String> ids) {
        List<String> pairs = new ArrayList<>();
        for (int i = 1; i < ids.size(); i++) {
            if (PrintSource.mirrorId(ids.get(i - 1)).equals(ids.get(i))) {
                pairs.add(ids.get(i - 1));
                pairs.add(ids.get(i));
            }
        }
        return pairs;
    }

    private void groupFront(String factory, String id, String orderId, String boardType, Boolean singleBoard,
                            List<GangedFormeSection> sections, boolean mirrored) {
        if (sections != null && !sections.isEmpty()) {
            groupGangedPlates(factory, id, sections, mirrored);
        } else if (TypesettingResult.REMAINDER_BOARD.equals(boardType) && StringUtils.isNotBlank(orderId)) {
            groupDirectRemainder(factory, id, orderId, mirrored);
        } else if (TypesettingResult.FULL_BOARD.equals(boardType)) {
            if (Boolean.TRUE.equals(singleBoard)) {
                groupForPrinting(factory, "normalized-single:" + id, sideIds(id, mirrored), id);
                return;
            }
            groupWaitingFullBoards(factory, orderId);
        }
    }

    private void groupWaitingFullBoards(String factory, String orderId) {
        if (StringUtils.isBlank(orderId)) {
            return;
        }
        // 直制残版已离开待拼版队列，满版仍须等它回调后一起打印。
        boolean waiting = layouts.existsPendingGanging(factory, orderId)
                || layouts.hasDirectRemainderInProgress(factory, orderId);
        List<TypesettingResult> gangedBoards = layouts.findCompletedGangingForOrder(factory, orderId);
        for (TypesettingResult ganged : gangedBoards) {
            if (ganged.getGangedSections() == null || ganged.getGangedSections().isEmpty()) {
                groupDirectRemainder(factory, ganged.getId(), orderId, hasMirror(ganged));
            } else {
                groupGangedPlates(factory, ganged.getId(), ganged.getGangedSections(), hasMirror(ganged));
            }
        }
        if (gangedBoards.isEmpty() && !waiting) {
            groupOrderPlates(factory, Set.of(orderId), List.of(), "normalized-order:" + factory + ":" + orderId);
        }
    }

    private void groupDirectRemainder(String factory, String id, String orderId, boolean mirrored) {
        groupOrderPlates(factory, Set.of(orderId), sideIds(id, mirrored), "normalized-ganging:" + id);
    }

    private void groupGangedPlates(String factory, String id, List<GangedFormeSection> sections, boolean mirrored) {
        Set<String> orders = sections.stream().map(GangedFormeSection::orderId)
                .filter(StringUtils::isNotBlank).collect(Collectors.toSet());
        groupOrderPlates(factory, orders, sideIds(id, mirrored), "normalized-ganging:" + id);
    }

    private void groupOrderPlates(String factory, Set<String> orders, List<String> gangedIds, String groupKey) {
        List<TypesettingResult> fullBoards = layouts.findNormalizedFullBoardsForOrders(factory, orders);
        if (fullBoards.stream().anyMatch(board -> board.getStatus() == TypesettingResultStatus.PENDING_FORME
                || board.getStatus() == TypesettingResultStatus.CONFIRM_IN_PROGRESS)) {
            return;
        }
        List<String> ids = new ArrayList<>();
        fullBoards.stream().sorted(Comparator.comparing(TypesettingResult::getOrderId).thenComparing(TypesettingResult::getId))
                .forEach(board -> ids.addAll(sideIds(board.getId(), hasMirror(board))));
        ids.addAll(gangedIds);
        groupForPrinting(factory, groupKey, ids, gangedIds.isEmpty() ? null : gangedIds.getFirst());
    }

    private void stageQuantityTasks(String factory, String plateId) {
        for (var plate : plates.findForGangedGroup(factory, List.of(plateId))) {
            if (!readyForGangedPrinting(plate)) {
                continue;
            }
            var sources = loadSources(factory, plateId);
            var pieces = resolvePrintQuantities(sources, plateId, 1);
            printTasks.insertGroupTasksIfAbsent(printTaskFactory.buildWaiting(
                    factory, normalizedFiles(plate, sources), pieces.keySet()));
        }
    }

    private void groupForPrinting(String factory, String groupKey, List<String> ids, String requiredPlateId) {
        groupForPrinting(factory, groupKey, ids, requiredPlateId, false);
    }

    private void groupForPrinting(String factory, String groupKey, List<String> ids, String requiredPlateId,
                                  boolean wholeGroupCompleted) {
        if (ids.isEmpty()) {
            return;
        }
        // 两个集合之间存在印版已写入、排版记录尚未完成的窗口。必须等待双方回调全部提交。
        List<String> pairs = pairedSides(ids);
        if (!wholeGroupCompleted && !pairs.isEmpty() && !layouts.allCompleted(factory, pairs)) {
            return;
        }
        String groupId = UUID.nameUUIDFromBytes(groupKey.getBytes(StandardCharsets.UTF_8)).toString();
        Map<String, PrintingPlate> byId = plates.findForGangedGroup(factory, ids).stream()
                .collect(Collectors.toMap(PrintingPlate::getId, plate -> plate));
        if (requiredPlateId != null && !canJoinGangedGroup(byId.get(requiredPlateId), groupId)) {
            return;
        }
        for (int i = 0; i < pairs.size(); i += 2) {
            PrintingPlate front = byId.get(pairs.get(i));
            PrintingPlate back = byId.get(pairs.get(i + 1));
            if (front == null || back == null
                    || canJoinGangedGroup(front, groupId) != canJoinGangedGroup(back, groupId)) {
                return;
            }
        }
        List<PrintingPlate> members = ids.stream().map(byId::get).filter(plate -> canJoinGangedGroup(plate, groupId)).toList();
        if (wholeGroupCompleted && members.size() != ids.size()) {
            return;
        }
        List<PrintingPlate> pending = members.stream().filter(this::readyForGangedPrinting).toList();
        if (pending.isEmpty()) {
            return;
        }

        PrintingPlateGroup group = new PrintingPlateGroup(groupId, members.stream().map(PrintingPlate::getId).toList());
        String reservedCode = members.stream().filter(plate -> groupId.equals(plate.getGroupId()))
                .map(PrintingPlate::getDeviceCode).filter(StringUtils::isNotBlank).findFirst().orElse(null);
        var targets = printTaskFactory.forGroup(factory, reservedCode);
        var device = targets.device();
        if (!plates.reserveGangedGroup(factory, group, device.getDeviceCode(), device.getDeviceName())) {
            throw new IllegalStateException("印版分组状态已变化，请重试制版回调：" + groupId);
        }
        List<TypesettingPrintTask> tasks = new ArrayList<>();
        Map<String, Map<String, Integer>> quantitiesByPlate = new LinkedHashMap<>();
        for (PrintingPlate plate : pending) {
            if (plate.getLeaveQuantity() == null || plate.getLeaveQuantity() <= 0) {
                throw new IllegalStateException("印版待打印数量无效：" + plate.getId());
            }
            Map<String, PrintSource> sources = loadSources(factory, plate.getId());
            Map<String, Integer> quantities = resolvePrintQuantities(sources, plate.getId(), plate.getLeaveQuantity());
            var files = normalizedFiles(plate, sources);
            tasks.addAll(printTaskFactory.build(targets, files, quantities.keySet(), false));
            if (!PrintSource.isReprint(plate.getId()) && !PrintSource.isMirror(plate.getId(), plate.getTypesettingId())) {
                quantitiesByPlate.put(plate.getId(), quantities);
            }
        }
        quantitiesByPlate.forEach((id, quantities) -> productionPieces.preparePlateForPrinting(factory, id, quantities));
        // 全组工件准备就绪才发布任务。写入中断时仍可由下一次回调按同一组补齐。
        printTasks.insertGroupTasksIfAbsent(tasks);
        plates.openGangedGroupForPrinting(factory, group);
        log.info("自动分组已进入待打印，manufacturerMetaId={}, groupId={}, plateIds={}", factory, groupId, group.plateIds());
    }

    private PrintTaskFactory.PlateFiles normalizedFiles(PrintingPlate plate, Map<String, PrintSource> sources) {
        var element = plate.getElement();
        if (element == null || element.getPlt() == null || StringUtils.isAnyBlank(element.getJson(),
                element.getFormeSvg(), element.getPlt().getNormal(), element.getPlt().getReverse())) {
            throw new IllegalStateException("自动分组印版缺少 JSON、SVG 或 PLT 文件：" + plate.getId());
        }
        Set<String> marks = new LinkedHashSet<>();
        if (plate.getMarks() != null) {
            marks.addAll(plate.getMarks().values());
        }
        for (PrintSource source : sources.values()) {
            if (source.marks() != null) {
                marks.addAll(source.marks().values());
            }
        }
        return new PrintTaskFactory.PlateFiles(plate.getId(), plate.getTypesettingId(), element.getJson(),
                element.getFormeSvg(), marks, List.of(element.getPlt().getNormal(), element.getPlt().getReverse()));
    }

    private boolean canJoinGangedGroup(PrintingPlate plate, String groupId) {
        return plate != null && (Objects.equals(groupId, plate.getGroupId())
                || (plate.getGroupId() == null && readyForGangedPrinting(plate)));
    }

    private boolean readyForGangedPrinting(PrintingPlate plate) {
        return plate.getStatus() == PrintingPlateStatus.WAITING || plate.getStatus() == PrintingPlateStatus.PENDING_GROUPING;
    }

    public void startById(String manufacturerMetaId, String id, String authenticatedManufacturerId) {
        String manufacturerId = manufacturer(manufacturerMetaId, authenticatedManufacturerId);
        if (!plates.startPrinting(manufacturerId, plateId(id))) {
            throw new IllegalArgumentException("印版不存在或不在待打印状态");
        }
    }

    public void completeById(String manufacturerMetaId, String id, String authenticatedManufacturerId) {
        String manufacturerId = manufacturer(manufacturerMetaId, authenticatedManufacturerId);
        PrintCompletion completion = plates.beginCompletion(manufacturerId, plateId(id));
        if (completion == null) {
            throw new IllegalArgumentException("印版不存在、未开始打印或剩余数量无效");
        }
        if (completion.leaveQuantity() > 0 && !PrintSource.isReprint(completion.plateId())
                && !PrintSource.isMirror(completion.plateId(), completion.typesettingId())) {
            productionPieces.completePrinting(manufacturerId, completion.completionId(),
                    resolvePrintQuantities(loadSources(manufacturerId, completion.plateId()),
                            completion.plateId(), completion.leaveQuantity()));
        }
        if (!plates.completePrinting(completion)) {
            throw new IllegalArgumentException("印版已发生变化，请刷新后重试");
        }
    }

    private Map<String, Integer> resolvePrintQuantities(Map<String, PrintSource> sources, String plateId, int copies) {
        Map<String, Integer> quantities = new LinkedHashMap<>();
        var sheet = sources.get(plateId);
        if (sheet.requestedCopies() != null) {
            // 同图各段引用同一来源。保留全部切割位置，只按需求数量划转和报备。
            var cells = sheet.cells();
            int effective = (int) Math.min((long) copies * cells.size(), sheet.requestedCopies());
            accumulate(cells.getFirst().getSourceId(), effective, sources, new HashSet<>(), quantities);
        } else {
            accumulate(plateId, copies, sources, new HashSet<>(), quantities);
        }
        return quantities;
    }

    /** 按层批量加载；同一个子印版只读取一次，但每条引用都要计入实际用量。 */
    private Map<String, PrintSource> loadSources(String manufacturerId, String plateId) {
        Map<String, PrintSource> sources = new HashMap<>();
        Set<String> pending = Set.of(plateId);
        while (!pending.isEmpty()) {
            Set<String> next = new HashSet<>();
            for (PrintSource source : plates.findPrintSources(manufacturerId, pending)) {
                sources.put(source.id(), source);
                if (source.cells() == null || (!plateId.equals(source.id())
                        && PrintSource.isMirror(source.id(), source.typesettingId()))) {
                    continue;
                }
                for (TypesettingSourceCell cell : source.cells()) {
                    if (cell != null && TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())
                            && StringUtils.isNotBlank(cell.getSourceId())) {
                        next.add(cell.getSourceId());
                    }
                }
            }
            if (!sources.keySet().containsAll(pending)) {
                throw new IllegalArgumentException("印版引用的排版记录不存在，无法完成打印");
            }
            next.removeAll(sources.keySet());
            pending = next;
        }
        return sources;
    }

    private void accumulate(String id, int copies, Map<String, PrintSource> sources, Set<String> path,
                            Map<String, Integer> quantities) {
        PrintSource source = sources.get(id);
        // 顶层反面按自己的来源收集下载资源，嵌套的反面不能重复计入正面数量。
        if (source.cells() == null || (!path.isEmpty() && PrintSource.isMirror(id, source.typesettingId()))) {
            return;
        }
        if (!path.add(id)) {
            throw new IllegalArgumentException("印版来源存在循环引用：" + id);
        }
        for (TypesettingSourceCell cell : source.cells()) {
            if (cell == null || StringUtils.isBlank(cell.getSourceId())) {
                continue;
            }
            int quantity = Math.multiplyExact(copies, cell.getQuantity() == null || cell.getQuantity() <= 0
                    ? 1 : cell.getQuantity());
            if (TypesettingSourceType.PART.getCode().equals(cell.getSourceType())) {
                quantities.merge(cell.getSourceId(), quantity, Math::addExact);
            } else if (TypesettingSourceType.TYPESETTING.getCode().equals(cell.getSourceType())) {
                accumulate(cell.getSourceId(), quantity, sources, path, quantities);
            }
        }
        path.remove(id);
    }

    private String plateId(String id) {
        if (StringUtils.isBlank(id)) {
            throw new IllegalArgumentException("印版 ID 不能为空");
        }
        return id.trim();
    }

    private String manufacturer(String requested, String authenticated) {
        String manufacturerId = StringUtils.trimToNull(requested);
        if (StringUtils.isNotBlank(authenticated)) {
            if (manufacturerId != null && !authenticated.equals(manufacturerId)) {
                throw new IllegalArgumentException("不能操作其他制造商的印版");
            }
            return authenticated;
        }
        if (manufacturerId == null) {
            throw new IllegalArgumentException("manufacturerMetaId 不能为空");
        }
        return manufacturerId;
    }
}
