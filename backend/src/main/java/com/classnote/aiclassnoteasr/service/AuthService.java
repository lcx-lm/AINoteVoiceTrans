package com.classnote.aiclassnoteasr.service;

import com.classnote.aiclassnoteasr.common.ApiException;
import com.classnote.aiclassnoteasr.common.ErrorCode;
import com.classnote.aiclassnoteasr.dto.AuthResponse;
import com.classnote.aiclassnoteasr.dto.ForgotPasswordRequest;
import com.classnote.aiclassnoteasr.dto.LoginRequest;
import com.classnote.aiclassnoteasr.dto.RegisterRequest;
import com.classnote.aiclassnoteasr.entity.RefreshToken;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.mapper.RefreshTokenMapper;
import com.classnote.aiclassnoteasr.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class AuthService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserMapper userMapper;
    private final RefreshTokenMapper refreshTokenMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(
            UserMapper userMapper,
            RefreshTokenMapper refreshTokenMapper,
            PasswordEncoder passwordEncoder,
            JwtService jwtService
    ) {
        this.userMapper = userMapper;
        this.refreshTokenMapper = refreshTokenMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String username = request.username().trim();
        if (userMapper.findByUsername(username) != null) {
            throw new ApiException(ErrorCode.USERNAME_ALREADY_EXISTS);
        }

        User user = new User();
        user.setId(UUID.randomUUID().toString());
        user.setUsername(username);
        user.setRealName(blankToNull(request.realName()));
        user.setPhone(blankToNull(request.phone()));
        user.setStudentId(blankToNull(request.studentId()));
        user.setCollege(blankToNull(request.college()));
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setDisabled(false);
        user.setDailyJobLimit(50);
        user.setDailyGenerateLimit(300);
        user.setDailyTokenLimit(500000L);
        user.setCreatedAt(System.currentTimeMillis());

        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            throw new ApiException(ErrorCode.USERNAME_ALREADY_EXISTS);
        }

        return issueTokens(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        // 登录以「学号 + 密码」为主；兼容老客户端用用户名登录
        String studentId = trimToEmpty(request.studentId());
        String username = trimToEmpty(request.username());
        User user = null;
        if (!studentId.isEmpty()) {
            user = userMapper.findByStudentId(studentId);
        }
        if (user == null && !username.isEmpty()) {
            user = userMapper.findByUsername(username);
        }

        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
        }
        if (Boolean.TRUE.equals(user.getDisabled())) {
            throw new ApiException(ErrorCode.ACCOUNT_DISABLED);
        }

        return issueTokens(user);
    }

    /** 忘记密码第一步：真实姓名 + 学号 + 手机号核对身份，通过返回一次性 resetToken。 */
    public String verifyPasswordReset(ForgotPasswordRequest request) {
        String studentId = trimToEmpty(request.account());
        String realName = trimToEmpty(request.college());
        if (studentId.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请输入学号");
        }
        if (realName.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请输入真实姓名");
        }
        String phone = trimToEmpty(request.phone());
        if (phone.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请输入手机号");
        }
        User user = userMapper.findByStudentIdAndProfile(studentId, realName, phone);
        if (user == null) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "姓名、学号或手机号不匹配，请核对后重试");
        }
        String token = generateOpaqueToken();
        resetTokens.put(token, new ResetToken(user.getId(), System.currentTimeMillis() + RESET_TOKEN_TTL_MS));
        return token;
    }

    /** 忘记密码第二步：凭 resetToken 设置新密码，两次输入必须一致。 */
    public void resetPassword(String resetToken, String newPassword, String confirmPassword) {
        if (resetToken == null || resetToken.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请先完成身份核对");
        }
        ResetToken entry = resetTokens.get(resetToken);
        if (entry == null || entry.expiresAt < System.currentTimeMillis()) {
            resetTokens.remove(resetToken);
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "身份核对已过期，请重新提交");
        }
        String pwd = newPassword == null ? "" : newPassword;
        if (pwd.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "请输入新密码");
        }
        if (pwd.length() < 6 || pwd.length() > 64) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "密码长度必须为 6-64 位");
        }
        if (!pwd.equals(confirmPassword == null ? "" : confirmPassword)) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "前后输入的密码不一致");
        }
        userMapper.updatePasswordHash(entry.userId, passwordEncoder.encode(pwd));
        refreshTokenMapper.revokeAllActiveByUserId(entry.userId, System.currentTimeMillis());
        resetTokens.remove(resetToken);
    }

    private static final long RESET_TOKEN_TTL_MS = 10 * 60 * 1000L;
    private final java.util.Map<String, ResetToken> resetTokens =
            new java.util.concurrent.ConcurrentHashMap<>();

    private record ResetToken(String userId, long expiresAt) {
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 轮换 refreshToken。检测到被轮换过的旧 token 再次使用时，
     * 吊销该用户全部活跃 refreshToken，防止令牌重放。
     *
     * noRollbackFor = ApiException.class 用于保证：
     * 重用检测触发 revokeAllActiveByUserId 后，即使随后抛出 ApiException，
     * 吊销操作仍然会提交。
     */
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResponse refresh(String rawRefreshToken) {
        long now = System.currentTimeMillis();
        String tokenHash = hashToken(rawRefreshToken);
        RefreshToken stored = refreshTokenMapper.findByTokenHash(tokenHash);

        if (stored == null) {
            throw new ApiException(ErrorCode.REFRESH_TOKEN_INVALID, "refreshToken 无效");
        }

        if (stored.getRevokedAt() != null) {
            if (stored.getReplacedById() != null) {
                refreshTokenMapper.revokeAllActiveByUserId(stored.getUserId(), now);
            }
            throw new ApiException(ErrorCode.REFRESH_TOKEN_INVALID, "refreshToken 已失效");
        }

        if (stored.getExpiresAt() <= now) {
            throw new ApiException(ErrorCode.REFRESH_TOKEN_INVALID, "refreshToken 已过期");
        }

        User user = userMapper.findById(stored.getUserId());
        if (user == null) {
            throw new ApiException(ErrorCode.UNAUTHENTICATED, "用户不存在");
        }
        if (Boolean.TRUE.equals(user.getDisabled())) {
            throw new ApiException(ErrorCode.ACCOUNT_DISABLED);
        }

        IssuedRefreshToken newRefresh = createRefreshToken(user.getId());

        int rotated = refreshTokenMapper.markRotated(
                stored.getId(),
                now,
                newRefresh.entity().getId()
        );
        if (rotated != 1) {
            throw new ApiException(ErrorCode.REFRESH_TOKEN_INVALID, "refreshToken 已失效");
        }

        refreshTokenMapper.insert(newRefresh.entity());
        return buildResponse(user, newRefresh);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        RefreshToken stored = refreshTokenMapper.findByTokenHash(hashToken(rawRefreshToken));
        if (stored != null && stored.getRevokedAt() == null) {
            refreshTokenMapper.revoke(stored.getId(), System.currentTimeMillis());
        }
    }

    private AuthResponse issueTokens(User user) {
        IssuedRefreshToken refresh = createRefreshToken(user.getId());
        refreshTokenMapper.insert(refresh.entity());
        return buildResponse(user, refresh);
    }

    private AuthResponse buildResponse(User user, IssuedRefreshToken refresh) {
        String accessToken = jwtService.generateAccessToken(user);
        return new AuthResponse(
                accessToken,
                refresh.rawValue(),
                "Bearer",
                jwtService.getAccessExpireSeconds(),
                new AuthResponse.UserSummary(user.getId(), user.getUsername(),
                        user.getStudentId(), user.getCollege(),
                        user.getRealName(), user.getPhone())
        );
    }

    private IssuedRefreshToken createRefreshToken(String userId) {
        long now = System.currentTimeMillis();
        String rawValue = generateOpaqueToken();

        RefreshToken entity = new RefreshToken();
        entity.setId(UUID.randomUUID().toString());
        entity.setUserId(userId);
        entity.setTokenHash(hashToken(rawValue));
        entity.setIssuedAt(now);
        entity.setExpiresAt(now + jwtService.getRefreshExpireSeconds() * 1000L);
        entity.setRevokedAt(null);
        entity.setReplacedById(null);
        entity.setClientLabel(null);

        return new IssuedRefreshToken(rawValue, entity);
    }

    private String generateOpaqueToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private record IssuedRefreshToken(String rawValue, RefreshToken entity) {
    }
}