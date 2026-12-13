package com.rogerproject.fishminer.common;

import java.util.Arrays;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

/** 先核对连接目标，再允许 Spring 初始化数据源和 Flyway。 */
public final class DatabaseGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
        validate(context.getEnvironment());
    }

    static void validate(Environment env) {
        String[] profiles = env.getActiveProfiles();
        if (profiles.length != 1 || !Arrays.asList("dev", "test").contains(profiles[0])) {
            throw new IllegalStateException("请显式指定 dev 或 test 环境");
        }
        String db = "fishminer_" + profiles[0];
        String url = env.getRequiredProperty("spring.datasource.url");
        if (!url.matches("jdbc:postgresql://[a-zA-Z0-9._-]+(:[0-9]+)?/" + Pattern.quote(db))
                || !url.equals(env.getProperty("spring.flyway.url", url))
                || !url.equals(env.getProperty("spring.datasource.hikari.jdbc-url", url))) {
            throw new IllegalStateException("数据库必须指向本环境的 " + db);
        }
        if (env.getRequiredProperty("spring.datasource.username").equals(env.getRequiredProperty("spring.flyway.user"))) {
            throw new IllegalStateException("迁移与运行账户必须分离");
        }
    }
}
