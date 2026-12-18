package com.mes.application.command.typesetting.layout;

import com.mes.application.command.typesetting.support.OssTagUploadService;
import com.mes.domain.manufacturer.typesetting.enums.TypesettingLayoutMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class GridCrossQrLayoutBuildService extends CrossQrLayoutBuildService {

    @Autowired
    public GridCrossQrLayoutBuildService(OssTagUploadService ossTagUploadService,
                                         QrLayoutOrderIdResolver qrLayoutOrderIdResolver,
                                         QrLayoutRedoResolver qrLayoutRedoResolver) {
        super(ossTagUploadService, qrLayoutOrderIdResolver, qrLayoutRedoResolver);
    }

    public GridCrossQrLayoutBuildService(OssTagUploadService ossTagUploadService,
                                         QrLayoutOrderIdResolver qrLayoutOrderIdResolver) {
        super(ossTagUploadService, qrLayoutOrderIdResolver);
    }

    @Override
    public TypesettingLayoutMode supportMode() {
        return TypesettingLayoutMode.GRID_TYPESETTING_PLT_QR_CROSS;
    }

    /**
     * 处理逻辑与 CrossQrLayoutBuildService 完全一致，仅 supportMode 不同。
     */
    @Override
    public FormeLayoutBuildResult build(FormeBuildContext context) {
        return super.build(context);
    }
}
