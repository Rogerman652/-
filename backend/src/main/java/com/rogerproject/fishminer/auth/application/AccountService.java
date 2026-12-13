package com.rogerproject.fishminer.auth.application;

import com.rogerproject.fishminer.auth.domain.IdentityRules;
import com.rogerproject.fishminer.auth.domain.Tokens;
import com.rogerproject.fishminer.auth.persistence.AuthMapper;
import com.rogerproject.fishminer.common.web.ApiException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static com.rogerproject.fishminer.auth.domain.Tokens.hash;

@Service
public class AccountService {
    public record Session(boolean authenticated, String account, String csrfToken, long expiresAtMs) {}
    public record Recovery(String account, String recoveryCode) {}
    public record Grant(String token, Session session) {}
    private static final Duration ANONYMOUS = Duration.ofMinutes(30);
    private static final Duration ABSOLUTE = Duration.ofDays(7);
    private static final Duration INACTIVE = Duration.ofHours(24);

    private final AuthMapper mapper;
    private final Clock clock;
    private final PasswordEncoder passwords;
    private final Tokens tokens;
    private final String dummy;

    public AccountService(AuthMapper mapper, Clock clock, PasswordEncoder passwords, Tokens tokens) {
        this.mapper = mapper;
        this.clock = clock;
        this.passwords = passwords;
        this.tokens = tokens;
        dummy = passwords.encode(tokens.create());
    }

    private Instant now() {
        return Instant.ofEpochMilli(clock.millis());
    }

    public AuthMapper.Session lookup(String token) {
        return token == null ? null : mapper.touch(hash(token), now());
    }

    public Grant anonymous() {
        return issue(null, null);
    }

    private Grant issue(String id, String account) {
        Instant now = now();
        String token = tokens.create();
        mapper.create(hash(token), id, now, now.plus(id == null ? ANONYMOUS : ABSOLUTE));
        long expires = now.plus(id == null ? ANONYMOUS : INACTIVE).toEpochMilli();
        return new Grant(token, new Session(id != null, account, tokens.csrf(token), expires));
    }

    public Recovery register(String rawAccount, String password) {
        String account = IdentityRules.account(rawAccount);
        String encoded = passwords.encode(IdentityRules.password(password, "password"));
        String code = tokens.create();
        if (mapper.register(account, encoded, hash(code), now()) == 0) {
            throw new ApiException(409, "ACCOUNT_TAKEN", "该账号已注册");
        }
        return new Recovery(account, code);
    }

    private static ApiException invalidCredentials() {
        return new ApiException(401, "INVALID_CREDENTIALS", "账号或凭据无效");
    }

    private AuthMapper.Account authenticate(String account, String password) {
        IdentityRules.password(password, "password");
        var user = mapper.lock(IdentityRules.account(account));
        if (!passwords.matches(password, user == null ? dummy : user.passwordHash()) || user == null) {
            throw invalidCredentials();
        }
        return user;
    }

    @Transactional
    public Grant login(String account, String password, byte[] oldHash) {
        var user = authenticate(account, password);
        if (mapper.revoke(oldHash) != 1) throw ApiException.unauthenticated();
        return issue(user.id(), user.account());
    }

    @Transactional
    public Recovery recover(String rawAccount, String recovery, String newPassword) {
        String account = IdentityRules.account(rawAccount);
        IdentityRules.password(newPassword, "newPassword");
        if (recovery == null || recovery.isEmpty()) throw ApiException.invalid("recoveryCode", "请输入恢复码");
        var user = mapper.lock(account);
        if (user == null || !MessageDigest.isEqual(user.recoveryHash(), hash(recovery))) {
            throw invalidCredentials();
        }
        String code = tokens.create();
        mapper.updateCredentials(user.id(), passwords.encode(newPassword), hash(code), now());
        mapper.revokeAll(user.id());
        return new Recovery(account, code);
    }

    @Transactional
    public String renew(String account, String password, byte[] sessionHash) {
        var user = authenticate(account, password);
        if (mapper.checkOwner(sessionHash, user.id()) == null) throw ApiException.unauthenticated();
        String code = tokens.create();
        mapper.updateCredentials(user.id(), user.passwordHash(), hash(code), now());
        return code;
    }

    public void logout(byte[] sessionHash) {
        mapper.revoke(sessionHash);
    }
}
