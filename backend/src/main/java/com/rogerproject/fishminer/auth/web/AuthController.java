package com.rogerproject.fishminer.auth.web;

import com.rogerproject.fishminer.auth.application.AccountService;
import com.rogerproject.fishminer.common.web.Api;
import com.rogerproject.fishminer.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    public record Credentials(
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 4, maxLength = 24) String account,
            @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 12, maxLength = 64, format = "password") String password) {}
    public record Reset(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) String account,
                        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String recoveryCode,
                        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 12, maxLength = 64, format = "password") String newPassword) {}
    public record Renew(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 12, maxLength = 64, format = "password") String password) {}
    public record Logout() {}

    private final AccountService accounts;
    private final boolean secure;

    public AuthController(AccountService accounts, @Value("${PUBLIC_ORIGIN}") String origin) {
        this.accounts = accounts;
        secure = origin.startsWith("https://");
    }

    @GetMapping("/session")
    @Operation(summary = "查询或建立会话", description = "匿名会话有效 30 分钟。POST 需在 X-CSRF-Token 中携带本次响应的 csrfToken。")
    public ResponseEntity<ApiResponse> session(@RequestAttribute(SessionFilter.SESSION) AccountService.Session session) {
        return Api.ok(session);
    }

    @PostMapping("/register")
    @Operation(summary = "注册并签发一次性展示的恢复码", description = "注册后需单独登录。")
    public ResponseEntity<ApiResponse> register(@RequestBody Credentials input) {
        return Api.ok("注册成功，请妥善保存恢复码", accounts.register(input.account(), input.password()));
    }

    @PostMapping("/login")
    @Operation(summary = "登录并轮换会话和 CSRF 值")
    public ResponseEntity<ApiResponse> login(@RequestBody Credentials input,
            @RequestAttribute(SessionFilter.HASH) byte[] hash, HttpServletResponse response) {
        var grant = accounts.login(input.account(), input.password(), hash);
        SessionFilter.cookie(response, grant.token(), secure);
        return Api.ok(grant.session());
    }

    @PostMapping("/recover")
    @Operation(summary = "消费恢复码，重置密码并撤销所有登录会话")
    public ResponseEntity<ApiResponse> recover(@RequestBody Reset input) {
        return Api.ok("密码已重置，请保存新恢复码并重新登录",
                accounts.recover(input.account(), input.recoveryCode(), input.newPassword()));
    }

    @PostMapping("/recovery-code")
    @Operation(summary = "使用当前密码重签恢复码，旧码立即失效")
    public ResponseEntity<ApiResponse> renew(@RequestBody Renew input,
            @RequestAttribute(SessionFilter.SESSION) AccountService.Session session,
            @RequestAttribute(SessionFilter.HASH) byte[] hash) {
        return Api.ok(Map.of("recoveryCode", accounts.renew(session.account(), input.password(), hash)));
    }

    @PostMapping("/logout")
    @Operation(summary = "退出当前会话，保留角色存档及挂机状态")
    public ResponseEntity<ApiResponse> logout(@RequestBody Logout input, @RequestAttribute(SessionFilter.HASH) byte[] hash,
            HttpServletResponse response) {
        accounts.logout(hash);
        SessionFilter.cookie(response, "", secure);
        return Api.ok(null);
    }
}
