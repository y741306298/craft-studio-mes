package com.mes.domain.manufacturer.printingPlate.vo;

import org.apache.commons.lang3.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** 成员按请求顺序保存在各印版的 groupId、groupOrder 上。 */
public record PrintingPlateGroup(String groupId, List<String> plateIds) {
    public static PrintingPlateGroup create(List<String> plateIds) {
        if (plateIds == null || plateIds.isEmpty() || plateIds.stream().anyMatch(StringUtils::isBlank)) {
            throw new IllegalArgumentException("分组印版 ID 不能为空");
        }
        List<String> members = plateIds.stream().map(String::trim).toList();
        if (new HashSet<>(members).size() != members.size()) {
            throw new IllegalArgumentException("分组印版 ID 不能重复");
        }
        return new PrintingPlateGroup(UUID.randomUUID().toString(), members);
    }
}
