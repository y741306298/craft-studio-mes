package com.mes.application.command.printingPlate;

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
import com.mes.domain.manufacturer.typesetting.vo.TypesettingSourceCell;
import com.piliofpala.craftstudio.shared.domain.base.repository.PagedResult;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class AppPrintingPlateService {
    private final PrintingPlateRepository plates;
    private final ProductionPieceService productionPieces;

    public PagedResult<PrintingPlate> list(PrintingPlateListRequest request, String authenticatedManufacturerId) {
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
        if (request.startTime() != null) {
            filters.put("createTime_gte", request.startTime());
        }
        if (request.endTime() != null) {
            filters.put("createTime_lte", request.endTime());
        }
        if (StringUtils.isNotBlank(request.groupId())) {
            filters.put("groupId", request.groupId().trim());
        }
        if (StringUtils.isNotBlank(request.orderId())) {
            filters.put("orderId", request.orderId().trim());
        }
        long total = plates.filterTotal(filters);
        List<PrintingPlate> items = (long) (current - 1) * size >= total
                ? List.of() : plates.findPage(filters, current, size);
        return new PagedResult<>(items, total, size, current);
    }

    public PrintingPlateGroup group(PrintingPlateGroupRequest request, String authenticatedManufacturerId) {
        String manufacturerId = manufacturer(request.manufacturerMetaId(), authenticatedManufacturerId);
        PrintingPlateGroup group = PrintingPlateGroup.create(request.plateIds());
        if (!plates.assignGroup(manufacturerId, group)) {
            throw new IllegalArgumentException("只能选择本厂未分组的待分组、已生成或待打印印版，请刷新后重试");
        }
        return group;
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
        if (completion.leaveQuantity() > 0
                && !PrintSource.isMirror(completion.plateId(), completion.typesettingId())) {
            Map<String, PrintSource> sources = loadSources(manufacturerId, completion.plateId());
            Map<String, Integer> quantities = new HashMap<>();
            accumulate(completion.plateId(), completion.leaveQuantity(), sources, new HashSet<>(), quantities);
            productionPieces.completePrinting(manufacturerId, completion.completionId(), quantities);
        }
        if (!plates.completePrinting(completion)) {
            throw new IllegalArgumentException("印版已发生变化，请刷新后重试");
        }
    }

    /** 按层批量加载；同一个子印版只读取一次，但每条引用都要计入实际用量。 */
    private Map<String, PrintSource> loadSources(String manufacturerId, String plateId) {
        Map<String, PrintSource> sources = new HashMap<>();
        Set<String> pending = Set.of(plateId);
        while (!pending.isEmpty()) {
            Set<String> next = new HashSet<>();
            for (PrintSource source : plates.findPrintSources(manufacturerId, pending)) {
                sources.put(source.id(), source);
                if (source.cells() == null || PrintSource.isMirror(source.id(), source.typesettingId())) {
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
        if (source.cells() == null || PrintSource.isMirror(id, source.typesettingId())) {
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
