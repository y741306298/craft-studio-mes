package com.mes.interfaces.api.platform.manufacturerSide.manufacturer;

import com.alibaba.fastjson.JSON;
import com.mes.application.command.device.AppDeviceService;
import com.mes.application.command.auth.AppLoginService;
import com.mes.application.command.manufacturerMeta.AppManufacturerDeviceCfgService;
import com.mes.application.dto.req.manufacturerMeta.ManufacturerFactoryDeviceBindRequest;
import com.mes.application.dto.req.manufacturerMeta.ManufacturerFactoryDeviceUnbindRequest;
import com.mes.application.dto.req.manufacturerMeta.ManufacturerDeviceCfgListRequest;
import com.mes.application.dto.req.manufacturerMeta.ManufacturerFactoryDownloadTaskRequest;
import com.mes.application.dto.req.manufacturerMeta.ManufacturerDeviceCfgRequest;
import com.mes.application.dto.resp.PagedApiResponse;
import com.mes.application.dto.resp.manufacturerMeta.DeviceCfgSummary;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.domain.manufacturer.device.entity.Device;
import com.mes.domain.manufacturer.device.enums.DeviceType;
import com.mes.domain.manufacturer.manufacturerMeta.entity.ManufacturerDeviceCfg;
import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import com.piliofpala.craftstudio.shared.domain.base.repository.PagedQuery;
import com.piliofpala.craftstudio.shared.domain.base.repository.PagedResult;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

@RestController
@RequestMapping("/api/manufacturerSide/deviceCfg")
public class ManufacturerDeviceCfgController {

    @Autowired
    private AppManufacturerDeviceCfgService appDeviceCfgService;

    @Autowired
    private AppDeviceService appDeviceService;

    @Autowired
    private AppLoginService appLoginService;

    Logger logger = Logger.getLogger(ManufacturerDeviceCfgController.class.getName());

    /**
     * 分页查询设备配置列表（根据制造商 ID）
     * @param request 分页请求参数
     * @return 分页查询结果
     */
    @PostMapping("/list")
    public PagedApiResponse<DeviceCfgSummary> listDeviceCfgs(
            @Valid @RequestBody ManufacturerDeviceCfgListRequest request) {

        PagedQuery query = request.toPagedQuery();
        String manufacturerMetaId = request.getManufacturerMetaId();
        PagedResult<ManufacturerDeviceCfg> result = appDeviceCfgService.findDeviceCfgsByConditions(
                manufacturerMetaId, request.getDeviceName(), request.getDeviceType(), query);
        Collection<ManufacturerDeviceCfg> items = result.items();
        Map<String, Device> devicesByInfoId = appDeviceService.findByDeviceInfoIds(
                items.stream().map(ManufacturerDeviceCfg::getDeviceInfoId).toList());
        List<DeviceCfgSummary> responses = new ArrayList<DeviceCfgSummary>();
        for (ManufacturerDeviceCfg item : items) {
            String deviceInfoId = item.getDeviceInfoId();
            DeviceCfgSummary summary = DeviceCfgSummary.from(item);
            Device byDeviceInfoId = devicesByInfoId.get(deviceInfoId);
            if (byDeviceInfoId != null) {
                summary.setBrand(byDeviceInfoId.getBrand());
                summary.setDeviceProcedures(byDeviceInfoId.getDeviceProcedures());
            }
            responses.add(summary);
        }
        return PagedApiResponse.success(responses, query.getCurrent(), query.getSize(), result.total());
    }
    /**
     * 根据 ID 获取设备配置详情
     * @param id 设备 ID
     * @return 设备配置详情
     */
    @GetMapping("/{id}")
    public ApiResponse<DeviceCfgSummary> getDeviceCfgById(@PathVariable String id) {
        ManufacturerDeviceCfg deviceCfg = appDeviceCfgService.findById(id);
        DeviceCfgSummary response = DeviceCfgSummary.from(deviceCfg);
        return ApiResponse.success(response);
    }

    /**
     * 新增设备配置
     * @param request 新增请求参数
     * @return 操作结果
     */
    @PostMapping("/add")
    public ApiResponse<String> addDeviceCfg(@Valid @RequestBody ManufacturerDeviceCfgRequest request) {
        ManufacturerDeviceCfg deviceCfg = request.toDomainEntity();
        appDeviceCfgService.addDeviceCfg(deviceCfg);
        return ApiResponse.success("success");
    }

    /**
     * 编辑设备配置
     * @param request 编辑请求参数
     * @return 操作结果
     */
    @PostMapping("/edit")
    public ApiResponse<String> updateDeviceCfg(@Valid @RequestBody ManufacturerDeviceCfgRequest request) {
        ManufacturerDeviceCfg existingCfg = appDeviceCfgService.findById(request.getId());
        if (existingCfg == null) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.badParams, "设备配置不存在");
        }

        ManufacturerDeviceCfg updatedCfg = request.toDomainEntity();
        updatedCfg.setId(existingCfg.getId());
        updatedCfg.setCreateTime(existingCfg.getCreateTime());

        appDeviceCfgService.updateDeviceCfg(updatedCfg);
        return ApiResponse.success("success");
    }

    /**
     * 删除设备配置
     * @param id 设备 ID
     * @return 操作结果
     */
    @DeleteMapping("/{id}")
    public ApiResponse<String> deleteDeviceCfg(@PathVariable String id) {
        appDeviceCfgService.deleteDeviceCfg(id);
        return ApiResponse.success("success");
    }

    /**
     * 查询工厂设备列表（根据 jwtToken 自动识别工厂）
     * @param jwtToken 登录 token（header）
     * @return 工厂设备信息
     */
    @GetMapping("/factory/list")
    public ApiResponse<List<ManufacturerFactoryDeviceResp>> listFactoryDevices(
            @RequestHeader("jwtToken") String jwtToken) {
        String manufacturerMetaId = appLoginService.getManufacturerMetaIdByToken(jwtToken);
        List<ManufacturerDeviceCfg> cfgList = appDeviceCfgService.listDeviceCfgsByManufacturerId(manufacturerMetaId);
        List<ManufacturerFactoryDeviceResp> response = new ArrayList<ManufacturerFactoryDeviceResp>();
        for (ManufacturerDeviceCfg cfg : cfgList) {
            if (cfg.getDeviceType() != DeviceType.PRINT) {
                continue;
            }
            ManufacturerFactoryDeviceResp item = new ManufacturerFactoryDeviceResp();
            item.setId(cfg.getId());
            item.setName(cfg.getDeviceName());
            item.setSn(cfg.getDeviceType() != null ? cfg.getDeviceType().getCode() : null);
            item.setCode(cfg.getDeviceCode());
            item.setBound(cfg.isBound());
            response.add(item);
        }
        return ApiResponse.success(response);
    }

    /**
     * 绑定工厂设备（POST 请求体中的 id 为 ManufacturerDeviceCfg 数据 id）
     * @param request 请求体
     * @return 绑定结果
     */
    @PostMapping("/factory/bind")
    public ApiResponse<ManufacturerFactoryDeviceBindResp> bindFactoryDevice(
            @Valid @RequestBody ManufacturerFactoryDeviceBindRequest request) {
        ManufacturerDeviceCfg cfg;
        try {
            cfg = appDeviceCfgService.bindDeviceById(request.getId());
        } catch (IllegalStateException ex) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.badParams, ex.getMessage());
        }
        if (cfg == null) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.notFound, "设备不存在");
        }

        ManufacturerFactoryDeviceBindResp response = new ManufacturerFactoryDeviceBindResp();
        response.setName(cfg.getDeviceName());
        response.setSn(cfg.getDeviceType() != null ? cfg.getDeviceType().getCode() : null);
        response.setCode(cfg.getDeviceCode());
        response.setVersion(cfg.getBoundVersion());
        ApiResponse<ManufacturerFactoryDeviceBindResp> apiResponse = ApiResponse.success(response);
        apiResponse.setMessage("succes");
        return apiResponse;
    }

    /**
     * 解绑工厂设备（根据 jwtToken + ManufacturerDeviceCfg.id）
     * @param jwtToken 登录 token（header）
     * @param request 请求体
     * @return 解绑结果
     */
    @PostMapping("/factory/unbind")
    public ApiResponse<String> unbindFactoryDevice(
            @RequestHeader("jwtToken") String jwtToken,
            @Valid @RequestBody ManufacturerFactoryDeviceUnbindRequest request) {
        String manufacturerMetaId = appLoginService.getManufacturerMetaIdByToken(jwtToken);
        ManufacturerDeviceCfg cfg = appDeviceCfgService.unbindDeviceByManufacturerAndId(
                manufacturerMetaId, request.getId());
        if (cfg == null) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.notFound, "设备不存在");
        }
        return ApiResponse.success("success");
    }

    /** 按 typesettingCode 下载指定印版的 PLT 文件，可重复调用。 */
    @GetMapping("/factory/task/plt/download")
    public ApiResponse<ManufacturerFactoryDownloadTaskResp> downloadPlatePlt(
            @RequestParam(name = "code", required = false) String code) {
        var item = new ManufacturerFactoryDownloadTaskResp();
        item.setPlts(appDeviceCfgService.downloadPltsByCode(code));
        item.setId(code.trim());
        item.setImamges(List.of());
        item.setJsons(List.of());
        return ApiResponse.success(item);
    }

    /**
     * 领取下载任务
     * @param request 机器信息（设备id与绑定版本）
     * @return 下载任务列表
     */
    @PostMapping("/factory/task/claim")
    public ApiResponse<List<ManufacturerFactoryDownloadTaskResp>> claimFactoryDownloadTasks(
            @Valid @RequestBody ManufacturerFactoryDownloadTaskRequest request) {
        List<TypesettingDownloadTaskData> tasks;
        try {
            tasks = appDeviceCfgService.listDownloadTasksByDeviceCfg(
                    request.getMachine().getId(), request.getMachine().getVersion());
        } catch (IllegalStateException ex) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.OutdatedMachineBind, ex.getMessage());
        }

        if (tasks == null) {
            return ApiResponse.fail(ApiResponse.RepStatusCode.notFound, "设备不存在");
        }

        List<ManufacturerFactoryDownloadTaskResp> response = new ArrayList<ManufacturerFactoryDownloadTaskResp>();
        for (TypesettingDownloadTaskData task : tasks) {
            response.add(buildDownloadTaskResp(task));
        }

        ApiResponse<List<ManufacturerFactoryDownloadTaskResp>> apiResponse = ApiResponse.success(response);
        apiResponse.setMessage("succes");
        return apiResponse;
    }

    /** 按印版编码批量下载 PLT 文件，可重复调用。 */
    @PostMapping("/factory/task/plt/download/batch")
    public ApiResponse<List<ManufacturerFactoryDownloadTaskResp>> batchDownloadPlatePlt(
            @RequestBody(required = false) List<String> codes) {
        return ApiResponse.success(appDeviceCfgService.downloadPltsByCodes(codes).stream()
                .map(ManufacturerFactoryDownloadTaskResp::fromPlt).toList());
    }

    @GetMapping("/factory/task/download")
    public ApiResponse<ManufacturerFactoryDownloadTaskResp> downloadFactoryTask(@RequestParam String id) {
        TypesettingDownloadTaskData task = appDeviceCfgService.listDownloadTasksByTypesettingCode(id);
        if (task == null) {
            throw new IllegalArgumentException("id为" + id + "并未查询到任何有效任务，下载失败");
        }
        ManufacturerFactoryDownloadTaskResp response = new ManufacturerFactoryDownloadTaskResp();
        response = this.buildDownloadTaskResp( task);
        response.setId(id);
        ApiResponse<ManufacturerFactoryDownloadTaskResp> apiResponse = ApiResponse.success(response);
        apiResponse.setMessage("succes");
        return apiResponse;
    }

    private ManufacturerFactoryDownloadTaskResp buildDownloadTaskResp(TypesettingDownloadTaskData task) {
        ManufacturerFactoryDownloadTaskResp item = new ManufacturerFactoryDownloadTaskResp();
        item.setId(task.getId());
        List<String> images = new ArrayList<>();
        if (task.getImamges() != null) {
            images.addAll(task.getImamges());
        }
        if (task.getMarks() != null) {
            images.addAll(task.getMarks());
        }
        item.setImamges(images);
        item.setPlts(task.getPlts());
        item.setJsons(task.getJsons());
        return item;
    }
}
