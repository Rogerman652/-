package com.rogerproject.fishminer.demo;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rogerproject.fishminer.auth.application.AccountService;
import com.rogerproject.fishminer.auth.domain.Tokens;
import com.rogerproject.fishminer.auth.web.AuthController;
import com.rogerproject.fishminer.auth.web.SecurityConfiguration;
import com.rogerproject.fishminer.character.application.CreationService;
import com.rogerproject.fishminer.character.web.CharacterController;
import com.rogerproject.fishminer.common.web.Errors;
import com.rogerproject.fishminer.common.web.JsonConfiguration;
import com.rogerproject.fishminer.gamedata.GameConfig;
import com.rogerproject.fishminer.settlement.application.GameService;
import com.rogerproject.fishminer.settlement.web.GameController;
import java.nio.file.Path;
import java.time.Clock;
import java.util.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.servlet.config.annotation.*;

@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration(exclude = {DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class,
        UserDetailsServiceAutoConfiguration.class})
@Import({JsonConfiguration.class, SecurityConfiguration.class, AccountService.class, AuthController.class, Errors.class,
        CreationService.class, CharacterController.class, GameService.class, GameController.class})
public class LocalDemo implements WebMvcConfigurer {
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getenv().getOrDefault("FM_DEMO_PORT", "8082"));
        if (port < 1024 || port > 65535) throw new IllegalArgumentException("无效的本地端口");
        SpringApplication.run(LocalDemo.class,
            "--server.address=127.0.0.1", "--server.port=" + port,
            "--PUBLIC_ORIGIN=http://127.0.0.1:" + port,
            "--spring.config.name=fishminer-local-demo",
            "--spring.web.resources.static-locations=" + Path.of("../frontend/dist").toRealPath().toUri(),
            "--spring.jackson.deserialization.fail-on-unknown-properties=true",
            "--spring.jackson.deserialization.fail-on-trailing-tokens=true",
            "--spring.jackson.parser.strict-duplicate-detection=true",
            "--springdoc.api-docs.enabled=false", "--springdoc.swagger-ui.enabled=false",
            "--server.error.include-message=never", "--server.error.include-stacktrace=never");
        String url = "http://127.0.0.1:" + port + "/";
        System.out.println("斗破放置 · 本地测试版 " + url);
        if (Boolean.getBoolean("fishminer.openBrowser")) {
            try {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(url));
            } catch (java.io.IOException | UnsupportedOperationException | SecurityException failure) {
                System.out.println("请在本机浏览器中打开 " + url);
            }
        }
    }

    @Bean Clock clock() { return Clock.systemUTC(); }
    @Bean GameConfig gameConfig() { return GameConfig.forTests(Path.of("../game-config")); }
    @Bean Tokens tokens() { return new Tokens(UUID.randomUUID().toString() + UUID.randomUUID()); }

    @Bean(destroyMethod = "close")
    DemoStore store(ObjectMapper mapper) throws Exception {
        return new DemoStore(Path.of(System.getenv().getOrDefault("FM_DEMO_HOME", "../demo/data")), mapper);
    }

    @Bean DemoGames games(DemoStore store, ObjectMapper mapper) {
        return new DemoGames(store, mapper);
    }

    @Bean FilterRegistrationBean<DemoTransaction> transaction(DemoStore store) {
        var registration = new FilterRegistrationBean<>(new DemoTransaction(store));
        registration.addUrlPatterns("/api/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 20);
        return registration;
    }

    @Bean
    @Order(1)
    SecurityFilterChain assets(HttpSecurity http) throws Exception {
        return http.securityMatcher(request -> !request.getRequestURI().startsWith("/api/"))
            .authorizeHttpRequests(a -> a.anyRequest().permitAll()).build();
    }

    @Override public void addViewControllers(ViewControllerRegistry registry) {
        for (String path : List.of("/", "/cultivation", "/study", "/gathering", "/crafting",
                "/hunting", "/inventory", "/reports")) {
            registry.addViewController(path).setViewName("forward:/index.html");
        }
    }
}
