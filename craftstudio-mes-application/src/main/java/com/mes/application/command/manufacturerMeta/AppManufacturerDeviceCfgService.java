package com.mes.application.command.manufacturerMeta;

import com.mes.domain.manufacturer.device.enums.DeviceType;
import com.mes.domain.manufacturer.manufacturerMeta.entity.ManufacturerDeviceCfg;
import com.mes.domain.manufacturer.manufacturerMeta.repository.ManufacturerDeviceCfgRepository;
import com.mes.domain.manufacturer.manufacturerMeta.service.ManufacturerDeviceCfgService;
import com.mes.domain.manufacturer.typesetting.entity.TypesettingPrintTask;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingPrintTaskStatus;
import com.mes.domain.manufacturer.typesetting.repository.TypesettingPrintTaskRepository;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import com.piliofpala.craftstudio.shared.domain.base.repository.PagedQuery;
import com.piliofpala.craftstudio.shared.domain.base.repository.PagedResult;
import io.micrometer.common.util.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Service
public class AppManufacturerDeviceCfgService {

    @Autowired
    private ManufacturerDeviceCfgService domainDeviceCfgService;

    @Autowired
    private ManufacturerDeviceCfgRepository manufacturerDeviceCfgRepository;

    @Autowired
    private TypesettingPrintTaskRepository typesettingPrintTaskRepository;

    public PagedResult<ManufacturerDeviceCfg> findDeviceCfgsByManufacturerId(String manufacturerMetaId, PagedQuery query) {
        if (query == null) {
            throw new IllegalArgumentException("分页参数不能为空");
        }
        List<ManufacturerDeviceCfg> items;
        long total;

        if (StringUtils.isBlank(manufacturerMetaId)) {
            items = manufacturerDeviceCfgRepository.list(query.getCurrent(), query.getSize());
            total = manufacturerDeviceCfgRepository.total();
        } else {
            items = domainDeviceCfgService.findDeviceCfgsByManufacturerId(manufacturerMetaId, (int) query.getCurrent(), query.getSize());
            total = domainDeviceCfgService.getTotalCountByManufacturerId(manufacturerMetaId);
        }

        return new PagedResult<ManufacturerDeviceCfg>(items, total, query.getSize(), query.getCurrent());
    }


    public PagedResult<ManufacturerDeviceCfg> findDeviceCfgsByConditions(String manufacturerMetaId, String deviceName, String deviceTypeCode, PagedQuery query) {
        if (query == null) {
            throw new IllegalArgumentException("分页参数不能为空");
        }
        if (StringUtils.isBlank(manufacturerMetaId)) {
            throw new IllegalArgumentException("制造商 ID 不能为空");
        }

        List<ManufacturerDeviceCfg> allItems = listDeviceCfgsByManufacturerId(manufacturerMetaId);
        List<ManufacturerDeviceCfg> filteredItems = new ArrayList<ManufacturerDeviceCfg>();
        String targetName = deviceName == null ? null : deviceName.trim().toLowerCase();
        DeviceType deviceType = StringUtils.isNotBlank(deviceTypeCode) ? DeviceType.getByCode(deviceTypeCode) : null;
        for (ManufacturerDeviceCfg item : allItems) {
            if (item == null) {
                continue;
            }
            if (StringUtils.isNotBlank(targetName)) {
                String currentName = item.getDeviceName() == null ? "" : item.getDeviceName().toLowerCase();
                if (!currentName.contains(targetName)) {
                    continue;
                }
            }
            if (deviceType != null && item.getDeviceType() != deviceType) {
                continue;
            }
            filteredItems.add(item);
        }

        filteredItems.sort((a, b) -> {
            if (a.getCreateTime() == null && b.getCreateTime() == null) {
                return 0;
            }
            if (a.getCreateTime() == null) {
                return 1;
            }
            if (b.getCreateTime() == null) {
                return -1;
            }
            return b.getCreateTime().compareTo(a.getCreateTime());
        });

        int fromIndex = (int) Math.max(0, (query.getCurrent() - 1) * query.getSize());
        int toIndex = Math.min(filteredItems.size(), fromIndex + query.getSize());
        List<ManufacturerDeviceCfg> pageItems = fromIndex >= filteredItems.size()
                ? new ArrayList<ManufacturerDeviceCfg>()
                : new ArrayList<ManufacturerDeviceCfg>(filteredItems.subList(fromIndex, toIndex));

        return new PagedResult<ManufacturerDeviceCfg>(pageItems, filteredItems.size(), query.getSize(), query.getCurrent());
    }

    public void addDeviceCfg(ManufacturerDeviceCfg command) {
        if (command == null) {
            throw new IllegalArgumentException("设备配置不能为空");
        }
        if (StringUtils.isBlank(command.getManufacturerMetaId())) {
            throw new IllegalArgumentException("制造商 ID 不能为空");
        }
        
        domainDeviceCfgService.addDeviceCfg(command);
    }
    
    public void updateDeviceCfg(ManufacturerDeviceCfg command) {
        if (command == null) {
            throw new IllegalArgumentException("设备配置不能为空");
        }
        if (StringUtils.isBlank(command.getId())) {
            throw new IllegalArgumentException("设备 ID 不能为空");
        }
        domainDeviceCfgService.updateDeviceCfg(command);
    }
    
    public void deleteDeviceCfg(String id) {
        if (StringUtils.isBlank(id)) {
            throw new IllegalArgumentException("ID 不能为空");
        }
        domainDeviceCfgService.deleteDeviceCfg(id);
    }
    
    public ManufacturerDeviceCfg findById(String id) {
        if (StringUtils.isBlank(id)) {
            throw new IllegalArgumentException("ID 不能为空");
        }
        return domainDeviceCfgService.findById(id);
    }

    public List<ManufacturerDeviceCfg> listDeviceCfgsByManufacturerId(String manufacturerMetaId) {
        if (StringUtils.isBlank(manufacturerMetaId)) {
            throw new IllegalArgumentException("制造商 ID 不能为空");
        }

        List<ManufacturerDeviceCfg> result = new ArrayList<ManufacturerDeviceCfg>();
        int current = 1;
        int size = 99;
        while (true) {
            List<ManufacturerDeviceCfg> pageItems =
                    domainDeviceCfgService.findDeviceCfgsByManufacturerId(manufacturerMetaId, current, size);
            if (pageItems == null || pageItems.isEmpty()) {
                break;
            }
            result.addAll(pageItems);
            if (pageItems.size() < size) {
                break;
            }
            current++;
        }
        return result;
    }

    public ManufacturerDeviceCfg bindDeviceById(String id) {
        if (StringUtils.isBlank(id)) {
            throw new IllegalArgumentException("设备id不能为空");
        }

        ManufacturerDeviceCfg cfg = domainDeviceCfgService.findById(id);
        if (cfg == null) {
            return null;
        }
        if (cfg.isBound()) {
            throw new IllegalStateException("绑定失败，机器已绑定");
        }
        if (cfg.getBoundVersion() == null) {
            cfg.setBoundVersion(1);
        }
        cfg.setBound(true);
        domainDeviceCfgService.updateDeviceCfg(cfg);
        return cfg;
    }

    public List<TypesettingDownloadTaskData> listDownloadTasksByDeviceCfg(String id, Integer version) {
        if (StringUtils.isBlank(id)) {
            throw new IllegalArgumentException("设备id不能为空");
        }
        if (version == null) {
            throw new IllegalArgumentException("绑定版本不能为空");
        }

        ManufacturerDeviceCfg cfg = domainDeviceCfgService.findById(id);
        if (cfg == null) {
            return null;
        }

        if (!cfg.isBound() || cfg.getBoundVersion() == null || !cfg.getBoundVersion().equals(version)) {
            throw new IllegalStateException("该设备已经解绑，需要重新绑定");
        }

        Map<String, Object> cfgFilters = new HashMap<String, Object>();
        cfgFilters.put("manufacturerMetaId", cfg.getManufacturerMetaId());
        cfgFilters.put("deviceCode", cfg.getDeviceCode());
        List<ManufacturerDeviceCfg> matchedCfgList = manufacturerDeviceCfgRepository.filterList(1, 1, cfgFilters);
        if (matchedCfgList == null || matchedCfgList.isEmpty()) {
            return new ArrayList<TypesettingDownloadTaskData>();
        }

        String currentDeviceInfoId = matchedCfgList.get(0).getDeviceInfoId();
        String currentDeviceCode = matchedCfgList.get(0).getDeviceCode();
        Map<String, Object> taskFilters = new HashMap<String, Object>();
        taskFilters.put("status", TypesettingPrintTaskStatus.PENDING.getCode());
        taskFilters.put("manufacturerMetaId", cfg.getManufacturerMetaId());
        List<TypesettingDownloadTaskData> result = new ArrayList<TypesettingDownloadTaskData>();

        int current = 1;
        int size = 200;
        while (true) {
            List<TypesettingPrintTask> pageItems = typesettingPrintTaskRepository.filterList(current, size, taskFilters);
            if (pageItems == null || pageItems.isEmpty()) {
                break;
            }
            for (TypesettingPrintTask task : pageItems) {
                if (task == null) {
                    continue;
                }
                List<String> targetDeviceCodes = task.getDeviceCode();
                if (targetDeviceCodes == null || targetDeviceCodes.isEmpty() || !targetDeviceCodes.contains(currentDeviceCode)) {
                    continue;
                }
                List<String> remainDeviceCodes = new ArrayList<String>(targetDeviceCodes);
                remainDeviceCodes.removeIf(currentDeviceCode::equals);
                task.setDeviceCode(remainDeviceCodes);

                List<String> targetDeviceInfoIds = task.getDeviceInfoId();
                List<String> remainDeviceInfoIds = targetDeviceInfoIds == null
                        ? new ArrayList<String>()
                        : new ArrayList<String>(targetDeviceInfoIds);
                remainDeviceInfoIds.removeIf(currentDeviceInfoId::equals);
                task.setDeviceInfoId(remainDeviceInfoIds);
                if (remainDeviceCodes.isEmpty()) {
                    task.setStatus(TypesettingPrintTaskStatus.CLAIMED.getCode());
                } else {
                    task.setStatus(TypesettingPrintTaskStatus.PENDING.getCode());
                }
                if (!typesettingPrintTaskRepository.updatePendingTargets(task, targetDeviceCodes)) {
                    continue;
                }
                if (task.getData() != null) {
                    if (StringUtils.isNotBlank(task.getTypesettingCode())) {
                        task.getData().setId(task.getTypesettingCode());
                    }
                    result.add(task.getData());
                }
            }
            if (pageItems.size() < size) {
                break;
            }
            current++;
        }
        return result;
    }

    private TypesettingDownloadTaskData copyDownloadTaskData(TypesettingDownloadTaskData source) {
        TypesettingDownloadTaskData copy = new TypesettingDownloadTaskData();
        copy.setId(source.getId());
        copy.setImamges(copyStringList(source.getImamges()));
        copy.setPlts(copyStringList(source.getPlts()));
        copy.setJsons(copyStringList(source.getJsons()));
        copy.setMarks(copyStringList(source.getMarks()));
        copy.setDeviceInfoId(source.getDeviceInfoId());
        copy.setDeviceInfoIds(copyStringList(source.getDeviceInfoIds()));
        copy.setDeviceCodes(copyStringList(source.getDeviceCodes()));
        return copy;
    }

    private List<String> copyStringList(List<String> source) {
        return source == null ? null : new ArrayList<String>(source);
    }


    /** 按印版主键重复下载，不检查或修改设备领取状态。 */
    public List<String> downloadPltsByCode(String code) {
        if (StringUtils.isBlank(code)) {
            throw new IllegalArgumentException("code 不能为空");
        }
        LinkedHashSet<String> files = new LinkedHashSet<>();
        for (TypesettingPrintTask task : typesettingPrintTaskRepository.findPltByCode(code.trim())) {
            if (task.getData() != null) {
                addAllNotBlank(files, task.getData().getPlts());
            }
        }
        if (files.isEmpty()) {
            throw new IllegalArgumentException("该印版没有可下载的 PLT 文件");
        }
        return List.copyOf(files);
    }

    public TypesettingDownloadTaskData listDownloadTasksByTypesettingCode(String typesettingCode) {
        if (StringUtils.isBlank(typesettingCode)) {
            throw new IllegalArgumentException("印版id不能为空");
        }
        Map<String, Object> filters = new HashMap<String, Object>();
        filters.put("typesettingCode", typesettingCode);
        List<TypesettingPrintTask> tasks = typesettingPrintTaskRepository.filterList(1, 100, filters);
        if (tasks == null || tasks.isEmpty()) {
            return null;
        }

        TypesettingDownloadTaskData merged = new TypesettingDownloadTaskData();
        LinkedHashSet<String> images = new LinkedHashSet<String>();
        LinkedHashSet<String> plts = new LinkedHashSet<String>();
        LinkedHashSet<String> jsons = new LinkedHashSet<String>();
        LinkedHashSet<String> marks = new LinkedHashSet<String>();
        LinkedHashSet<String> deviceInfoIds = new LinkedHashSet<String>();
        LinkedHashSet<String> deviceCodes = new LinkedHashSet<String>();

        for (TypesettingPrintTask task : tasks) {
            if (task == null || task.getData() == null) {
                continue;
            }
            TypesettingDownloadTaskData data = task.getData();
            if (StringUtils.isBlank(merged.getId())) {
                merged.setId(StringUtils.isNotBlank(task.getTypesettingCode())
                        ? task.getTypesettingCode()
                        : data.getId());
            }
            if (StringUtils.isBlank(merged.getDeviceInfoId())) {
                merged.setDeviceInfoId(data.getDeviceInfoId());
            }
            if (StringUtils.isNotBlank(data.getDeviceInfoId())) {
                deviceInfoIds.add(data.getDeviceInfoId());
            }
            addAllNotBlank(images, data.getImamges());
            addAllNotBlank(plts, data.getPlts());
            addAllNotBlank(jsons, data.getJsons());
            addAllNotBlank(marks, data.getMarks());
            addAllNotBlank(deviceInfoIds, data.getDeviceInfoIds());
            addAllNotBlank(deviceCodes, data.getDeviceCodes());
        }

        if (StringUtils.isBlank(merged.getId()) && images.isEmpty() && plts.isEmpty() && jsons.isEmpty()
                && marks.isEmpty() && deviceInfoIds.isEmpty() && deviceCodes.isEmpty()) {
            return null;
        }
        merged.setImamges(new ArrayList<String>(images));
        merged.setPlts(new ArrayList<String>(plts));
        merged.setJsons(new ArrayList<String>(jsons));
        merged.setMarks(new ArrayList<String>(marks));
        merged.setDeviceInfoIds(new ArrayList<String>(deviceInfoIds));
        merged.setDeviceCodes(new ArrayList<String>(deviceCodes));
        return merged;
    }

    /** 按请求顺序合并每张印版的 PLT 文件，重复下载不改变任务领取状态。 */
    public List<TypesettingDownloadTaskData> downloadPltsByCodes(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            throw new IllegalArgumentException("印版编码列表不能为空");
        }
        Map<String, LinkedHashSet<String>> filesByCode = new LinkedHashMap<>();
        for (String code : codes) {
            if (StringUtils.isBlank(code)) {
                throw new IllegalArgumentException("印版编码不能为空");
            }
            filesByCode.computeIfAbsent(code.trim(), key -> new LinkedHashSet<>());
        }
        for (TypesettingPrintTask task : typesettingPrintTaskRepository.findPltByCodes(filesByCode.keySet())) {
            LinkedHashSet<String> files = filesByCode.get(task.getTypesettingCode());
            if (files != null && task.getData() != null) {
                addAllNotBlank(files, task.getData().getPlts());
            }
        }
        List<TypesettingDownloadTaskData> downloads = new ArrayList<>();
        filesByCode.forEach((code, files) -> {
            if (!files.isEmpty()) {
                TypesettingDownloadTaskData item = new TypesettingDownloadTaskData();
                item.setId(code);
                item.setPlts(List.copyOf(files));
                downloads.add(item);
            }
        });
        return downloads;
    }

    private void addAllNotBlank(LinkedHashSet<String> target, List<String> source) {
        if (source == null || source.isEmpty()) {
            return;
        }
        for (String item : source) {
            if (StringUtils.isNotBlank(item)) {
                target.add(item);
            }
        }
    }

    public ManufacturerDeviceCfg unbindDeviceByManufacturerAndId(String manufacturerMetaId, String id) {
        if (StringUtils.isBlank(manufacturerMetaId)) {
            throw new IllegalArgumentException("制造商 ID 不能为空");
        }
        if (StringUtils.isBlank(id)) {
            throw new IllegalArgumentException("设备id不能为空");
        }

        ManufacturerDeviceCfg cfg = domainDeviceCfgService.findById(id);
        if (cfg == null) {
            return null;
        }
        if (!manufacturerMetaId.equals(cfg.getManufacturerMetaId())) {
            return null;
        }
        cfg.setBound(false);
        cfg.setBoundVersion(cfg.getBoundVersion() == null ? 1 : cfg.getBoundVersion() + 1);
        domainDeviceCfgService.updateDeviceCfg(cfg);
        return cfg;
    }
}
