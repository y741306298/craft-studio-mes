package com.mes.interfaces.api.platform.manufacturerSide.normalizedLayout;

import com.mes.application.command.typesetting.AppTypesettingService.AutoLayoutResult;
import com.mes.application.command.typesetting.NormalizedLayoutService;
import com.mes.domain.base.repository.ApiResponse;
import com.mes.interfaces.api.config.ManufacturerSideAuthInterceptor;
import com.mes.interfaces.api.test.CompbusGangingService;
import com.mes.interfaces.api.test.RemainderBoardGangingService;
import com.mes.interfaces.api.test.RemainderBoardGangingService.QuantityResult;
import com.mes.interfaces.api.test.RemainderBoardGangingService.UploadResult;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Date;

/** 规范化排版。手动补提与后台自动触发使用相同的整单校验和制版流程。 */
@RestController
@RequestMapping("/api/manufacturerSide/normalizedLayout")
@RequiredArgsConstructor
public class NormalizedLayoutController {
    private final NormalizedLayoutService layouts;
    private final RemainderBoardGangingService ganging;
    private final ObjectProvider<CompbusGangingService> compbus;

    @PostMapping("/autoLayout")
    public ApiResponse<AutoLayoutResult> autoLayout(
            @RequestParam("orderId") String orderId,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedFactory) {
        return ApiResponse.success(layouts.autoLayout(orderId, authenticatedFactory));
    }

    @PostMapping("/gangUpByQuantity")
    public ApiResponse<QuantityResult> gangUpByQuantity(
            @RequestParam(value = "typesettingResultId", defaultValue = "") String typesettingResultId,
            @RequestParam(value = "totalQuantity", defaultValue = "") String totalQuantity,
            @RequestParam(value = "targetWidth", defaultValue = "") String targetWidth,
            @RequestParam(value = "targetHeight", defaultValue = "") String targetHeight,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedFactory) throws InterruptedException {
        int quantity;
        try {
            quantity = Integer.parseInt(totalQuantity.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("总数量必须为正整数");
        }
        BigDecimal width;
        int height;
        try {
            width = new BigDecimal(targetWidth.trim());
            height = new BigDecimal(targetHeight.trim()).intValueExact();
        } catch (NumberFormatException | ArithmeticException ex) {
            throw new IllegalArgumentException("请传入目标宽度 targetWidth 和整数高度 targetHeight，单位为毫米");
        }
        return ApiResponse.success(ganging.gangUpByQuantity(typesettingResultId, quantity, width, height,
                authenticatedFactory, compbus.getIfAvailable()));
    }

    @PostMapping("/gangUpRemainderBoards")
    public ResponseEntity<ApiResponse<UploadResult>> gangUpRemainderBoards(
            @RequestParam("manufacturerMetaId") String manufacturerMetaId,
            @RequestParam("startTime") @DateTimeFormat(pattern = "uuuu-MM-dd HH:mm:ss") LocalDateTime startTime,
            @RequestParam("endTime") @DateTimeFormat(pattern = "uuuu-MM-dd HH:mm:ss") LocalDateTime endTime,
            @RequestAttribute(name = ManufacturerSideAuthInterceptor.MANUFACTURER_META_ID_ATTRIBUTE, required = false)
            String authenticatedFactory) throws InterruptedException {
        String factory = StringUtils.trimToNull(manufacturerMetaId);
        if (factory == null || startTime.isAfter(endTime)) {
            return ResponseEntity.badRequest().body(ApiResponse.fail(400, "请指定工厂和有效的起止时间"));
        }
        if (authenticatedFactory != null && !factory.equals(authenticatedFactory.trim())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiResponse.fail(403, "只能拼版本工厂的残版"));
        }
        CompbusGangingService service = compbus.getIfAvailable();
        if (service == null) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ApiResponse.fail(503, "未启用残版拼版服务"));
        }
        ZoneOffset beijing = ZoneOffset.ofHours(8);
        return ResponseEntity.ok(ApiResponse.success(ganging.gangUpEligible(factory,
                Date.from(startTime.toInstant(beijing)), Date.from(endTime.toInstant(beijing)), service)));
    }
}
