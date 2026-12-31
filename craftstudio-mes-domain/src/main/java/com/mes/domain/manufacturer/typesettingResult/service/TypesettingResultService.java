package com.mes.domain.manufacturer.typesettingResult.service;

import com.mes.domain.delivery.packagingBox.entity.PackagingBox;
import com.mes.domain.manufacturer.printingPlate.entity.PrintingPlate;
import com.mes.domain.manufacturer.printingPlate.enums.PrintingPlateStatus;
import com.mes.domain.manufacturer.printingPlate.repository.PrintingPlateRepository;
import com.mes.domain.manufacturer.printingPlate.vo.PrintSource;
import com.mes.domain.manufacturer.printingPlate.vo.PrintingPlateElement;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingStatus;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingElement;
import com.mes.domain.manufacturer.typesettingResult.entity.TypesettingResult;
import com.mes.domain.manufacturer.typesettingResult.enums.BackFold;
import com.mes.domain.manufacturer.typesettingResult.enums.TypesettingResultStatus;
import com.mes.domain.manufacturer.typesettingResult.repository.TypesettingResultRepository;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultElement;
import com.mes.domain.manufacturer.typesettingResult.vo.TypesettingResultInfo;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TypesettingResultService {
    public static final String PRINT_OPERATION_PREFIX = "FORME_OP:PRINT:";

    private final TypesettingResultRepository resultRepository;
    private final PrintingPlateRepository plateRepository;

    public List<TypesettingResult> findResults(String manufacturerMetaId, String typesettingId) {
        return resultRepository.filterList(1, Integer.MAX_VALUE, batchFilters(manufacturerMetaId, typesettingId));
    }

    public List<String> findPendingRemainderManufacturers() {
        return resultRepository.findPendingRemainderManufacturers();
    }

    public List<TypesettingResult> findPendingRemainderBoards(String manufacturerMetaId, Date startTime, Date endTime) {
        List<TypesettingResult> fronts = resultRepository.findPendingRemainders(manufacturerMetaId, startTime, endTime)
                .stream().filter(board -> !PrintSource.isMirror(board.getId(), board.getTypesettingId())).toList();
        attachRemainderMirrors(manufacturerMetaId, fronts);
        return fronts;
    }

    public TypesettingResult findQuantityGangingSource(String id, String authenticatedFactory) {
        TypesettingResult source = resultRepository.findById(id);
        if (source == null || StringUtils.isBlank(source.getManufacturerMetaId())
                || (authenticatedFactory != null && !source.getManufacturerMetaId().equals(authenticatedFactory.trim()))
                || PrintSource.isMirror(source.getId(), source.getTypesettingId())
                || !TypesettingResult.REMAINDER_BOARD.equals(source.getBoardType())
                || !TypesettingLayoutMode.NORMALIZED_SHAPED_TYPESETTING.getCode().equals(source.getLayoutMode())
                || StringUtils.isBlank(source.getOrderId())
                || (source.getGangedSections() != null && !source.getGangedSections().isEmpty())) {
            throw new IllegalArgumentException("找不到本工厂可按量拼版的原始残版");
        }
        if (source.getStatus() == TypesettingResultStatus.PENDING_GANGING
                && !resultRepository.findActiveGangedSourceIds(List.of(source.getId())).isEmpty()) {
            throw new IllegalArgumentException("来源残版已被占用");
        }
        attachRemainderMirrors(source.getManufacturerMetaId(), List.of(source), false);
        return source;
    }

    /** 独立保存的反面按原排版批次和版序匹配，不占第二个拼版位置，时间范围以正面为准。 */
    private void attachRemainderMirrors(String factory, Collection<TypesettingResult> fronts) {
        attachRemainderMirrors(factory, fronts, true);
    }

    public TypesettingResultInfo quantityTemplate(String id, String factory) {
        return toInfo(findQuantityGangingSource(id, factory), null);
    }

    private void attachRemainderMirrors(String factory, Collection<TypesettingResult> fronts, boolean pendingOnly) {
        record Template(String batch, String code, String order) {}
        Map<Template, TypesettingResult> missing = new HashMap<>();
        for (TypesettingResult board : fronts) {
            if (board.getElement() != null && StringUtils.isBlank(board.getElement().getNestedMirrorSvg())
                    && StringUtils.isNotBlank(board.getTypesettingId())) {
                missing.put(new Template(PrintSource.mirrorId(board.getTypesettingId()), board.getTemplateCode(),
                        board.getOrderId()), board);
            }
        }
        if (missing.isEmpty()) {
            return;
        }
        List<String> batches = missing.keySet().stream().map(Template::batch).distinct().toList();
        Map<String, Object> filters = new HashMap<>(Map.of("manufacturerMetaId", factory,
                "typesettingId_in", batches, "boardType", TypesettingResult.REMAINDER_BOARD));
        if (pendingOnly) filters.put("status", TypesettingResultStatus.PENDING_GANGING.getCode());
        var mirrors = resultRepository.filterList(1, Integer.MAX_VALUE, filters);
        for (TypesettingResult mirror : mirrors) {
            TypesettingResult front = missing.get(new Template(mirror.getTypesettingId(), mirror.getTemplateCode(),
                    mirror.getOrderId()));
            if (front == null) {
                continue;
            }
            var back = mirror.getElement();
            if (back == null || StringUtils.isBlank(back.getNestedSvg()) || StringUtils.isNotBlank(front.getElement().getNestedMirrorSvg())) {
                throw new IllegalStateException("反面残版文件缺失或重复：" + mirror.getId());
            }
            front.getElement().setNestedMirrorSvg(back.getNestedSvg());
        }
    }

    public List<TypesettingResultInfo> findGangingSourceInfos(String manufacturerMetaId, List<String> sourceIds) {
        Map<String, TypesettingResult> byId = resultRepository.findByIds(sourceIds);
        List<TypesettingResult> fronts = sourceIds.stream().map(id -> {
            TypesettingResult board = byId.get(id);
            if (board == null || PrintSource.isMirror(board.getId(), board.getTypesettingId())
                    || !Objects.equals(manufacturerMetaId, board.getManufacturerMetaId())
                    || board.getStatus() != TypesettingResultStatus.PENDING_GANGING
                    || !TypesettingResult.REMAINDER_BOARD.equals(board.getBoardType())) {
                throw new IllegalArgumentException("来源残版不存在或已不在待拼版状态：" + id);
            }
            return board;
        }).toList();
        attachRemainderMirrors(manufacturerMetaId, fronts);
        return fronts.stream().map(board -> toInfo(board, null)).toList();
    }

    /** 与自动打印分组一致，同箱满版按印版主键升序，拼版中的残版随后按来源主键编号。 */
    public Map<String, Integer> parcelBoardPositions(String manufacturerMetaId, Collection<String> orderIds,
                                                    Collection<Integer> parcelNumbers) {
        record BoxGroup(String orderId, String batchId, int parcelNumber, int boxIndex, String boardType) {}
        var groups = resultRepository.findParcelMembers(manufacturerMetaId, orderIds, parcelNumbers).stream()
                .sorted(Comparator.comparing(TypesettingResult::getId))
                .collect(Collectors.groupingBy(board -> new BoxGroup(board.getOrderId(), board.getTypesettingId(),
                        board.getParcelNumber(), board.getBoardParcel().boxIndex(), board.getBoardType())));
        Map<String, Integer> positions = new HashMap<>();
        for (var boards : groups.values()) {
            var first = boards.getFirst();
            var parcel = first.getBoardParcel();
            boolean remainder = TypesettingResult.REMAINDER_BOARD.equals(first.getBoardType());
            // 同类来源板缺失时，补打不能将后面的板提前编号。残版的起始位置以装箱时的满版数为准。
            if (boards.size() != (remainder ? parcel.remainderCount() : parcel.fullCount())) {
                continue;
            }
            int position = remainder ? parcel.fullCount() : 0;
            for (var board : boards) {
                positions.put(board.getId(), ++position);
            }
        }
        return positions;
    }

    /** 旧单板残版可能已有 NONE/TWO 折法，但尚未选箱。制版重读来源时也必须沿用此次方案。 */
    public void packPendingSingles(List<TypesettingResultInfo> sources, Supplier<List<PackagingBox>> availableBoxes) {
        var missing = sources.stream().filter(BoardPacking::isSingleRemainder)
                .filter(source -> source.getBoardParcel() == null).toList();
        if (missing.isEmpty()) {
            return;
        }
        var boxes = availableBoxes.get();
        var plans = missing.stream().map(source -> BoardPacking.planSingleRemainder(source, boxes)).toList();
        for (var plan : plans) {
            var item = plan.items().getFirst();
            var source = item.board();
            resultRepository.assignSingleRemainderPacking(source.getManufacturerMetaId(), source.getId(),
                    plan.parcel(), item.fold());
            source.setBoardParcel(plan.parcel());
            source.setBackFold(item.fold());
        }
    }

    public int resolveGangingParcelNumber(TypesettingResultInfo source, IntSupplier nextParcelNumber) {
        if (source.getParcelNumber() != null) {
            return source.getParcelNumber();
        }
        List<TypesettingResult> batch = StringUtils.isBlank(source.getTypesettingId()) ? List.of()
                : resultRepository.filterList(1, Integer.MAX_VALUE, Map.of(
                        "manufacturerMetaId", source.getManufacturerMetaId(), "typesettingId", source.getTypesettingId()));
        return batch.stream().map(TypesettingResult::getParcelNumber).filter(Objects::nonNull).findFirst()
                .orElseGet(() -> {
                    // 同一原排版批次使用固定的一条记录领取包裹号，并发制版时复用已领取的值。
                    String anchorId = batch.stream().map(TypesettingResult::getId)
                            .min(Comparator.naturalOrder()).orElse(source.getId());
                    return resultRepository.assignParcelNumberIfMissing(
                            source.getManufacturerMetaId(), anchorId, nextParcelNumber.getAsInt());
                });
    }

    public List<PrintingPlate> findPlates(String manufacturerMetaId, String typesettingId) {
        return plateRepository.filterList(1, Integer.MAX_VALUE, batchFilters(manufacturerMetaId, typesettingId));
    }

    private Map<String, Object> batchFilters(String manufacturerMetaId, String typesettingId) {
        return Map.of("manufacturerMetaId", manufacturerMetaId,
                "typesettingId_in", List.of(typesettingId, typesettingId + "-Mirror"));
    }

    public Map<String, TypesettingResultInfo> findInfoByIds(Collection<String> ids) {
        Map<String, TypesettingResult> results = resultRepository.findByIds(ids);
        if (results.isEmpty()) return Map.of();
        Map<String, PrintingPlate> plates = plateRepository.findByIds(results.keySet());
        Map<String, TypesettingResultInfo> sources = new HashMap<>();
        results.forEach((id, result) -> sources.put(id, toInfo(result, plates.get(id))));
        return sources;
    }

    public TypesettingResultInfo findInfoById(String id) {
        TypesettingResult result = resultRepository.findById(id);
        return result == null ? null : toInfo(result, plateRepository.findById(id));
    }

    /** 读取原排版尺寸和制版状态，避免叠加已经生成的印版尺寸。 */
    public TypesettingResultInfo findResultInfoById(String id) {
        TypesettingResult result = resultRepository.findById(id);
        return result == null ? null : toInfo(result, null);
    }

    public List<TypesettingResultInfo> findInfosByTypesettingId(String typesettingId) {
        List<TypesettingResult> results = resultRepository.filterList(1, Integer.MAX_VALUE,
                Map.of("typesettingId", typesettingId));
        if (results.isEmpty()) {
            return List.of();
        }
        Map<String, PrintingPlate> plates = plateRepository.findByIds(results.stream().map(TypesettingResult::getId).toList());
        return results.stream().map(result -> toInfo(result, plates.get(result.getId()))).toList();
    }

    public TypesettingResultInfo findInfoByTemplate(String manufacturerMetaId, String typesettingId, String templateCode) {
        Map<String, Object> filters = new HashMap<>();
        filters.put("typesettingId", typesettingId);
        if (StringUtils.isNotBlank(manufacturerMetaId)) {
            filters.put("manufacturerMetaId", manufacturerMetaId);
        }
        if (StringUtils.isNotBlank(templateCode)) {
            filters.put("templateCode", templateCode);
        }
        return resultRepository.filterList(1, 1, filters).stream().findFirst()
                .map(result -> toInfo(result, plateRepository.findById(result.getId())))
                .orElse(null);
    }

    public List<TypesettingResultInfo> findByProductionPieceSourceIds(Collection<String> sourceIds) {
        return resultRepository.findByProductionPieceSourceIds(sourceIds).stream()
                .map(result -> toInfo(result, null)).toList();
    }

    public TypesettingResultInfo add(TypesettingResultInfo info) {
        return toInfo(resultRepository.add(toResult(info)), null);
    }

    public boolean reserveConfirmation(TypesettingResultInfo info, String previousStatus, String workflowId) {
        return !TypesettingResultStatus.COMPLETED.getCode().equals(previousStatus)
                && resultRepository.reserveConfirmation(info.getId(), info.getManufacturerMetaId(), previousStatus, workflowId);
    }

    public void restoreConfirmation(TypesettingResultInfo info, String workflowId, String reason) {
        resultRepository.restoreConfirmation(info.getId(), workflowId, info.getConfirmationPreviousStatus(), reason);
    }

    public void restoreUnsubmittedConfirmations(String workflowId, String reason) {
        resultRepository.restoreUnsubmittedConfirmations(workflowId, reason);
    }

    public void update(TypesettingResultInfo info, boolean generatedPlate) {
        PrintingPlate previousPlate = plateRepository.findById(info.getId());
        PrintingPlateStatus plateStatus = resolvePlateStatus(info);
        if (!generatedPlate) {
            TypesettingResult stored = resultRepository.findById(info.getId());
            boolean completed = stored != null && stored.getStatus() == TypesettingResultStatus.COMPLETED;
            if (completed && previousPlate == null) {
                throw new IllegalStateException("印版不存在：" + info.getId());
            }
            if (previousPlate != null && (completed || (stored != null
                    && stored.getStatus() == TypesettingResultStatus.PENDING) || isPrintStatus(previousPlate.getStatus()))) {
                plateRepository.update(toPlate(info, previousPlate, plateStatus, false));
                return;
            }
        }

        if (generatedPlate || previousPlate != null) {
            PrintingPlate plate = toPlate(info, previousPlate, plateStatus, generatedPlate);
            if (previousPlate == null) {
                plateRepository.add(plate);
            } else {
                plateRepository.update(plate);
            }
        }
        TypesettingResult result = toResult(info);
        if (generatedPlate) {
            result.setStatus(TypesettingResultStatus.COMPLETED);
            result.setRemark(null);
        }
        resultRepository.update(result);
    }

    public void prepareDirectForme(TypesettingResultInfo source, int parcelNumber) {
        resultRepository.prepareDirectForme(source.getManufacturerMetaId(), source.getId(), parcelNumber,
                source.getElement().getNestedMirrorSvg());
    }

    public void prepareQuantityDirectForme(TypesettingResultInfo source, int parcelNumber, int quantity,
                                           List<String> plateIds) {
        resultRepository.prepareDirectForme(source.getManufacturerMetaId(), source.getId(), parcelNumber,
                source.getElement().getNestedMirrorSvg(), quantity, plateIds);
    }

    public boolean hasPendingGanging(String manufacturerMetaId, String orderId) {
        return resultRepository.existsPendingGanging(manufacturerMetaId, orderId);
    }

    public void saveNormalizedPlate(TypesettingResultInfo info, PrintingPlateStatus status, String workflowId) {
        PrintingPlate plate = toPlate(info, null, status, true);
        // 只在印版记录保存板材宽度，原排版和制版文件各自保留原尺寸。
        plate.getElement().setWidth(BackFold.stockWidthMm(info.getElement().getWidth()));
        plate.setDeviceCode(null);
        plate.setDeviceName(null);
        plate.setRemark(null);
        plate.setCreateTime(null);
        plate.setUpdateTime(null);
        plateRepository.add(plate);
        completeConfirmation(info.getId(), workflowId);
    }

    /** MongoDB 跨集合写入中断时，已生成的印版可以补齐原排版结果的完成状态。 */
    public boolean completeExistingNormalizedPlate(String id, String workflowId) {
        PrintingPlate plate = plateRepository.findById(id);
        if (plate == null || (plate.getStatus() != PrintingPlateStatus.WAITING
                && plate.getStatus() != PrintingPlateStatus.PENDING_GROUPING)) {
            return false;
        }
        completeConfirmation(id, workflowId);
        return true;
    }

    private void completeConfirmation(String id, String workflowId) {
        if (!resultRepository.completeConfirmation(id, workflowId)) {
            throw new IllegalStateException("规范化制版任务状态已变化：" + id);
        }
    }

    public boolean compareAndSetPrintReport(String id, Integer expectedLeaveQuantity,
                                            int leaveQuantity, String status, String remark) {
        PrintingPlateStatus plateStatus = PrintingPlateStatus.getByCode(status);
        return isPrintStatus(plateStatus)
                && plateRepository.compareAndSetPrintReport(id, expectedLeaveQuantity, leaveQuantity, plateStatus, remark);
    }

    public void delete(TypesettingResultInfo info) {
        PrintingPlate plate = plateRepository.findById(info.getId());
        if (plate != null) {
            plateRepository.delete(plate);
        }
        resultRepository.delete(toResult(info));
    }

    public void markFailed(Collection<String> ids, String remark) {
        resultRepository.markFailed(ids, remark);
    }

    private TypesettingResult toResult(TypesettingResultInfo info) {
        TypesettingResult result = new TypesettingResult();
        BeanUtils.copyProperties(info, result, "element", "status");
        TypesettingResultStatus status = TypesettingStatus.DISPATCH_IN_PROGRESS.getCode().equals(info.getStatus())
                ? TypesettingResultStatus.CONFIRM_IN_PROGRESS : TypesettingResultStatus.getByCode(info.getStatus());
        result.setStatus(status == null && isPrintStatus(resolvePlateStatus(info))
                ? TypesettingResultStatus.CONFIRMED : status);
        if (info.getElement() != null) {
            TypesettingResultElement element = new TypesettingResultElement();
            BeanUtils.copyProperties(info.getElement(), element);
            result.setElement(element);
        }
        return result;
    }

    private TypesettingResultInfo toInfo(TypesettingResult result, PrintingPlate plate) {
        TypesettingResultInfo info = new TypesettingResultInfo();
        BeanUtils.copyProperties(result, info, "element", "status");
        info.setStatus(result.getStatus() == null ? null : result.getStatus().getCode());
        if (result.getElement() != null) {
            TypesettingElement element = new TypesettingElement();
            BeanUtils.copyProperties(result.getElement(), element);
            info.setElement(element);
        }
        if (plate == null) {
            return info;
        }
        if (plate.getStatus() != null && (result.getStatus() == TypesettingResultStatus.COMPLETED
                || result.getStatus() == TypesettingResultStatus.PENDING
                || (result.getStatus() == TypesettingResultStatus.CONFIRMED && isPrintStatus(plate.getStatus())))) {
            BeanUtils.copyProperties(plate, info, "element", "status", "remark");
            info.setStatus(plate.getStatus().getCode());
            if (result.getStatus() == TypesettingResultStatus.COMPLETED || plate.getRemark() != null) {
                info.setRemark(plate.getRemark());
            }
        }
        if (plate.getElement() != null) {
            if (info.getElement() == null) {
                info.setElement(new TypesettingElement());
            }
            BeanUtils.copyProperties(plate.getElement(), info.getElement());
        }
        return info;
    }

    private PrintingPlate toPlate(TypesettingResultInfo info, PrintingPlate previous, PrintingPlateStatus status,
                                  boolean generatedPlate) {
        PrintingPlate plate = new PrintingPlate();
        BeanUtils.copyProperties(info, plate, "element", "status");
        plate.setTypesettingCode(info.getTypesettingId());
        plate.setStatus(status == null ? PrintingPlateStatus.GENERATED : status);
        if (previous != null) {
            plate.setCreateTime(previous.getCreateTime());
            // 分组只属于印版，重新下发时排版结果视图不包含这两个字段。
            plate.setGroupId(previous.getGroupId());
            plate.setGroupOrder(previous.getGroupOrder());
        }
        if (info.getElement() != null) {
            PrintingPlateElement element = new PrintingPlateElement();
            BeanUtils.copyProperties(info.getElement(), element);
            if (!generatedPlate && previous != null && previous.getElement() != null) {
                element.setJson(previous.getElement().getJson());
                element.setPlt(previous.getElement().getPlt());
                element.setFormeSvg(previous.getElement().getFormeSvg());
            }
            plate.setElement(element);
        }
        return plate;
    }

    private PrintingPlateStatus resolvePlateStatus(TypesettingResultInfo info) {
        if (TypesettingStatus.DISPATCH_IN_PROGRESS.getCode().equals(info.getStatus())
                || (TypesettingStatus.CONFIRMED.getCode().equals(info.getStatus())
                && StringUtils.trimToEmpty(info.getRemark()).startsWith(PRINT_OPERATION_PREFIX))) {
            return PrintingPlateStatus.DISPATCHING;
        }
        return PrintingPlateStatus.getByCode(info.getStatus());
    }

    private boolean isPrintStatus(PrintingPlateStatus status) {
        return status == PrintingPlateStatus.PRINTING || status == PrintingPlateStatus.PRINTING_IN_PROGRESS
                || status == PrintingPlateStatus.COMPLETED;
    }
}
