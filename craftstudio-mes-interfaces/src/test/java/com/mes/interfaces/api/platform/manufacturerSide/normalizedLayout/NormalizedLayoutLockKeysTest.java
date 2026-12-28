package com.mes.interfaces.api.platform.manufacturerSide.normalizedLayout;

import com.mes.interfaces.api.handler.RequestValidator;
import com.mongodb.ConnectionString;
import com.mongodb.client.MongoDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NormalizedLayoutLockKeysTest {
    @EnableAspectJAutoProxy(proxyTargetClass = true)
    static class AopConfig {
    }

    @Test
    void startsWithRequestValidationAspectAndResolvesBothLockPrefixes() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.setEnvironment(new MockEnvironment().withProperty("mes.normalized-layout.lock-namespace", "test"));
            context.registerBean(MongoDatabaseFactory.class, () -> factory("mes"));
            context.register(AopConfig.class, RequestValidator.class, NormalizedLayoutLockKeys.class);
            context.refresh();

            var keys = context.getBean(NormalizedLayoutLockKeys.class);
            assertThat(AopUtils.isCglibProxy(keys)).isTrue();
            assertThat(keys.prefix("orders")).isEqualTo("mes:normalized-layout:test:orders:");
            assertThat(keys.prefix("batch")).isEqualTo("mes:normalized-layout:test:batch:");
        }
    }

    @Test
    void separatesProfilesDatabasesAndServersByDefault() {
        var test = new MockEnvironment();
        test.setActiveProfiles("test");
        var local = new MockEnvironment();
        local.setActiveProfiles("local");
        String key = prefix(test, "mes", "mongo-a");
        assertThat(key).startsWith("mes:normalized-layout:test:").endsWith(":batch:")
                .isNotEqualTo(prefix(local, "mes", "mongo-a"))
                .isNotEqualTo(prefix(test, "mes_dev", "mongo-a"))
                .isNotEqualTo(prefix(test, "mes", "mongo-b"));
    }

    @Test
    void replicasShareLocksAcrossProfileOrderHostOrderAndCredentialChanges() {
        var first = new MockEnvironment();
        first.setActiveProfiles("test", "mes");
        var second = new MockEnvironment();
        second.setActiveProfiles("mes", "test");
        assertThat(prefix(first, "orders_db", "user:secret@mongo-a,mongo-b"))
                .isEqualTo(prefix(second, "orders_db", "mongo-b:27017,mongo-a:27017"))
                .doesNotContain("user", "secret", "mongo-a", "mongo-b", "orders_db");
    }

    @Test
    void customMongoFactoryWithoutConnectionDetailsStillSeparatesDatabases() {
        var env = new MockEnvironment();
        var first = new NormalizedLayoutLockKeys(env, factory("mes"), null);
        var second = new NormalizedLayoutLockKeys(env, factory("mes_local"), null);
        assertThat(first.prefix("orders")).startsWith("mes:normalized-layout:default:")
                .isNotEqualTo(second.prefix("orders"));
    }

    @Test
    void blankNamespaceUsesDefaultProfilesAndExplicitNamespaceOverridesDiscovery() {
        var env = new MockEnvironment().withProperty("mes.normalized-layout.lock-namespace", "  ");
        env.setDefaultProfiles("dev");
        assertThat(prefix(env, "mes", "mongo")).startsWith("mes:normalized-layout:dev:");
        env.setProperty("mes.normalized-layout.lock-namespace", " factory-test ");
        assertThat(prefix(env, "mes", "mongo")).isEqualTo("mes:normalized-layout:factory-test:batch:");
    }

    private String prefix(MockEnvironment environment, String database, String hosts) {
        return new NormalizedLayoutLockKeys(environment, factory(database),
                () -> new ConnectionString("mongodb://" + hosts)).prefix("batch");
    }

    private MongoDatabaseFactory factory(String database) {
        var factory = mock(MongoDatabaseFactory.class);
        var db = mock(MongoDatabase.class);
        when(factory.getMongoDatabase()).thenReturn(db);
        when(db.getName()).thenReturn(database);
        return factory;
    }
}
