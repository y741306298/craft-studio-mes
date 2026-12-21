package com.mes.interfaces.api.config;

import com.mes.application.dto.req.manufacturerMeta.ManufacturerFactoryDownloadTaskRequest;
import com.mes.interfaces.api.platform.manufacturerSide.manufacturer.ManufacturerDeviceCfgController;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import java.lang.reflect.Type;

/** 仅制造商端领取任务时要求客户端版本，配置端共用请求类。 */
@ControllerAdvice(assignableTypes = ManufacturerDeviceCfgController.class)
public class FactoryTaskClaimVersionAdvice extends RequestBodyAdviceAdapter {

    private static final String MISSING_APP_VERSION = "appversion不能为空";

    @Override
    public boolean supports(MethodParameter parameter, Type targetType,
                            Class<? extends HttpMessageConverter<?>> converterType) {
        return targetType == ManufacturerFactoryDownloadTaskRequest.class;
    }

    @Override
    public Object afterBodyRead(Object body, HttpInputMessage inputMessage, MethodParameter parameter,
                                Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
        if (!(body instanceof ManufacturerFactoryDownloadTaskRequest request)
                || !StringUtils.hasText(request.getAppVersion())) {
            throw new IllegalArgumentException(MISSING_APP_VERSION);
        }
        return body;
    }

    @Override
    public Object handleEmptyBody(Object body, HttpInputMessage inputMessage, MethodParameter parameter,
                                  Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
        throw new IllegalArgumentException(MISSING_APP_VERSION);
    }
}