package com.mes.interfaces.api.platform.manufacturerSide.normalizedLayout;

import com.mongodb.ServerAddress;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.mongodb.autoconfigure.MongoConnectionDetails;
import org.springframework.core.env.Environment;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;

/** 共享 Redis 时，只有处理同一环境、同一业务库的实例才竞争同一时段。 */
@Component
public class NormalizedLayoutLockKeys {
    private final String prefix;

    public NormalizedLayoutLockKeys(Environment environment, MongoDatabaseFactory mongo,
                                    @Nullable MongoConnectionDetails connection) {
        String namespace = environment.getProperty("mes.normalized-layout.lock-namespace", "").strip();
        if (namespace.isEmpty()) {
            String[] active = environment.getActiveProfiles();
            String profiles = Arrays.stream(active.length == 0 ? environment.getDefaultProfiles() : active)
                    .sorted().collect(Collectors.joining(","));
            // 仅使用地址和实际库名，不把连接串、凭据或主机名写入 Redis 和日志。
            String hosts = connection == null ? "" : connection.getConnectionString().getHosts().stream()
                    .map(host -> new ServerAddress(host).toString()).distinct().sorted().collect(Collectors.joining(","));
            String target = hosts + "/" + mongo.getMongoDatabase().getName();
            namespace = profiles + ":" + UUID.nameUUIDFromBytes(target.getBytes(StandardCharsets.UTF_8));
        }
        prefix = "mes:normalized-layout:" + namespace + ":";
    }

    public String prefix(String task) {
        return prefix + task + ":";
    }
}
