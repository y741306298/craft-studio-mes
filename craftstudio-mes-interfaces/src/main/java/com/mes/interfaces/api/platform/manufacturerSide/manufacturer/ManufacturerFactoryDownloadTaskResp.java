package com.mes.interfaces.api.platform.manufacturerSide.manufacturer;

import com.mes.domain.manufacturer.typesetting.vo.TypesettingDownloadTaskData;
import lombok.Data;

import java.util.List;

@Data
public class ManufacturerFactoryDownloadTaskResp {
    private String id;
    private List<String> imamges;
    private List<String> plts;
    private List<String> jsons;

    public static ManufacturerFactoryDownloadTaskResp fromPlt(TypesettingDownloadTaskData task) {
        ManufacturerFactoryDownloadTaskResp item = new ManufacturerFactoryDownloadTaskResp();
        item.setId(task.getId());
        item.setPlts(task.getPlts());
        item.setImamges(List.of());
        item.setJsons(List.of());
        return item;
    }
}
