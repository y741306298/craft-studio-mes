package com.mes.application.command.typesetting.layout;

import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ShapedCircleQr5mmLayoutBuildService extends CircleQrLayoutBuildService {

    @Autowired
    public ShapedCircleQr5mmLayoutBuildService(OssTagUploadService ossTagUploadService,
                                               QrLayoutOrderIdResolver qrLayoutOrderIdResolver,
                                               QrLayoutRedoResolver qrLayoutRedoResolver) {
        super(ossTagUploadService, qrLayoutOrderIdResolver, qrLayoutRedoResolver);
    }

    public ShapedCircleQr5mmLayoutBuildService(OssTagUploadService ossTagUploadService,
                                               QrLayoutOrderIdResolver qrLayoutOrderIdResolver) {
        super(ossTagUploadService, qrLayoutOrderIdResolver);
    }

    @Override
    public TypesettingLayoutMode supportMode() {
        return TypesettingLayoutMode.SHAPED_CUTTING_PLT_QR_CIRCLE_5MM;
    }
}
