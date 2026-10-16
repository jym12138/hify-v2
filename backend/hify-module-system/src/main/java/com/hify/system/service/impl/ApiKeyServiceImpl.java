package com.hify.system.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.constant.CacheKey;
import com.hify.common.result.PageResult;
import com.hify.framework.security.apikey.ApiKeyAuthException;
import com.hify.framework.security.apikey.OpenApiPrincipal;
import com.hify.framework.util.RedisUtil;
import com.hify.system.domain.ApiKey;
import com.hify.system.dto.request.ApiKeyCreateRequest;
import com.hify.system.dto.request.ApiKeyQuery;
import com.hify.system.dto.request.ApiKeyStatusCommand;
import com.hify.system.dto.request.ApiKeyUpdateRequest;
import com.hify.system.dto.response.ApiKeyCreateVO;
import com.hify.system.dto.response.ApiKeyVO;
import com.hify.system.enums.ApiKeyStatusEnum;
import com.hify.system.enums.SystemErrorCode;
import com.hify.system.exception.SystemException;
import com.hify.system.mapper.ApiKeyMapper;
import com.hify.system.service.ApiKeyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * API Key 管理业务实现。
 *
 * <p>安全约定：明文只在 create 内存中出现并一次性返回；落库仅存 SHA-256 哈希；
 * 日志只打印 id 与掩码（hify_ab12****wxyz），严禁明文。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApiKeyServiceImpl extends ServiceImpl<ApiKeyMapper, ApiKey> implements ApiKeyService {

    /** 明文前缀（标识 Key 归属本系统） */
    private static final String KEY_PREFIX = "hify_";

    /** 前缀后随机字符长度（base62，约 238 bit 熵） */
    private static final int RANDOM_LENGTH = 40;

    /** 掩码中前缀明文展示的字符数（含 hify_） */
    private static final int VISIBLE_PREFIX_LENGTH = 10;

    /** 认证缓存 TTL：5 分钟（停用/删除时主动失效，兜底过期） */
    private static final long AUTH_CACHE_MINUTES = 5;

    /** last_used_at 回写节流：距上次回写不足 1 分钟则跳过（防高频写） */
    private static final long LAST_USED_WRITE_INTERVAL_MINUTES = 1;

    private static final char[] BASE62 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray();

    private final RedisUtil redisUtil;
    private final SecureRandom secureRandom = new SecureRandom();

    @Override
    public PageResult<ApiKeyVO> pageApiKeys(ApiKeyQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<ApiKey> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(query.getKeyword())) {
            wrapper.like(ApiKey::getName, query.getKeyword());
        }
        if (StringUtils.hasText(query.getStatus())) {
            wrapper.eq(ApiKey::getStatus, query.getStatus());
        }
        wrapper.orderByDesc(ApiKey::getCreateTime);

        Page<ApiKey> result = page(new Page<>(page, pageSize), wrapper);
        List<ApiKeyVO> list = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ApiKeyCreateVO create(ApiKeyCreateRequest request) {
        String plaintext = generatePlaintextKey();
        String hash = sha256Hex(plaintext);

        ApiKey apiKey = new ApiKey();
        apiKey.setAppId(request.getAppId());
        apiKey.setName(request.getName());
        apiKey.setKeyHash(hash);
        apiKey.setKeyPrefix(plaintext.substring(0, VISIBLE_PREFIX_LENGTH));
        apiKey.setKeySuffix(plaintext.substring(plaintext.length() - 4));
        apiKey.setStatus(ApiKeyStatusEnum.ENABLED.name());
        apiKey.setExpiresAt(request.getExpiresAt());
        save(apiKey);

        log.info("创建 API Key: id={}, name={}", apiKey.getId(), apiKey.getName());

        ApiKeyCreateVO vo = new ApiKeyCreateVO();
        copyToVO(apiKey, vo);
        vo.setApiKey(plaintext);
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ApiKeyVO update(Long id, ApiKeyUpdateRequest request) {
        ApiKey apiKey = getExisting(id);
        apiKey.setName(request.getName());
        apiKey.setAppId(request.getAppId());
        apiKey.setExpiresAt(request.getExpiresAt());
        updateById(apiKey);
        // 认证缓存里存的是 OpenApiPrincipal（含 appId / keyName），改名或换绑应用后必须清，
        // 否则开放对话接口最多 5 分钟仍按旧应用（旧模型/提示词/知识库）作答
        evictAuthCache(apiKey);
        return toVO(apiKey);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ApiKeyVO changeStatus(Long id, ApiKeyStatusCommand command) {
        ApiKey apiKey = getExisting(id);
        String target = command.getStatus();
        if (!target.equals(apiKey.getStatus())) {
            apiKey.setStatus(target);
            updateById(apiKey);
            // 停用/启用即时生效：清认证缓存（缓存键按哈希，当前请求后续即回源校验）
            evictAuthCache(apiKey);
            log.info("变更 API Key 状态: id={}, status={}", apiKey.getId(), target);
        }
        return toVO(apiKey);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        ApiKey apiKey = getExisting(id);
        removeById(id);
        evictAuthCache(apiKey);
        log.info("删除 API Key: id={}, name={}", apiKey.getId(), apiKey.getName());
    }

    @Override
    public OpenApiPrincipal authenticate(String plaintextKey) {
        String hash = sha256Hex(plaintextKey);
        String cacheKey = authCacheKey(hash);

        OpenApiPrincipal cached = redisUtil.get(cacheKey, OpenApiPrincipal.class);
        if (cached != null) {
            return cached;
        }

        ApiKey apiKey = getOne(new LambdaQueryWrapper<ApiKey>().eq(ApiKey::getKeyHash, hash), false);
        // 对外统一「无效」语义，不区分不存在/停用/过期，防枚举探测
        if (apiKey == null) {
            throw ApiKeyAuthException.invalid();
        }
        if (ApiKeyStatusEnum.DISABLED.name().equals(apiKey.getStatus())) {
            log.warn("API Key 已停用: keyId={}", apiKey.getId());
            throw ApiKeyAuthException.invalid();
        }
        if (apiKey.getExpiresAt() != null && apiKey.getExpiresAt().isBefore(LocalDateTime.now())) {
            log.warn("API Key 已过期: keyId={}", apiKey.getId());
            throw ApiKeyAuthException.invalid();
        }

        OpenApiPrincipal principal = new OpenApiPrincipal(apiKey.getId(), apiKey.getName(), apiKey.getAppId());
        redisUtil.set(cacheKey, principal, AUTH_CACHE_MINUTES, TimeUnit.MINUTES);
        touchLastUsed(apiKey);
        return principal;
    }

    /** 查 Key，不存在抛业务异常 */
    private ApiKey getExisting(Long id) {
        ApiKey apiKey = getById(id);
        if (apiKey == null) {
            throw new SystemException(SystemErrorCode.API_KEY_NOT_FOUND, "API Key 不存在: id=" + id);
        }
        return apiKey;
    }

    /** 回写最近使用时间（节流：间隔不足则跳过） */
    private void touchLastUsed(ApiKey apiKey) {
        LocalDateTime now = LocalDateTime.now();
        if (apiKey.getLastUsedAt() != null
                && apiKey.getLastUsedAt().isAfter(now.minusMinutes(LAST_USED_WRITE_INTERVAL_MINUTES))) {
            return;
        }
        update(new LambdaUpdateWrapper<ApiKey>()
                .eq(ApiKey::getId, apiKey.getId())
                .set(ApiKey::getLastUsedAt, now));
    }

    /** 生成明文：`hify_` + 40 位 base62（SecureRandom） */
    private String generatePlaintextKey() {
        StringBuilder sb = new StringBuilder(KEY_PREFIX.length() + RANDOM_LENGTH);
        sb.append(KEY_PREFIX);
        for (int i = 0; i < RANDOM_LENGTH; i++) {
            sb.append(BASE62[secureRandom.nextInt(BASE62.length)]);
        }
        return sb.toString();
    }

    /** SHA-256 → 小写 hex */
    private String sha256Hex(String plaintext) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(plaintext.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            // JDK 必带 SHA-256，不可达；按规范不吞异常
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    /** 认证缓存 key：hify:open:apikey:{hash}（模块私有，前缀引自 CacheKey） */
    private String authCacheKey(String hash) {
        return CacheKey.PREFIX + CacheKey.SEPARATOR + "open" + CacheKey.SEPARATOR + "apikey" + CacheKey.SEPARATOR + hash;
    }

    /** 清除认证缓存（停用/删除即时失效） */
    private void evictAuthCache(ApiKey apiKey) {
        redisUtil.delete(authCacheKey(apiKey.getKeyHash()));
    }

    /** 实体转 VO（私有，不散落到别处） */
    private ApiKeyVO toVO(ApiKey apiKey) {
        ApiKeyVO vo = new ApiKeyVO();
        copyToVO(apiKey, vo);
        return vo;
    }

    /** 公共字段拷贝 + 掩码拼装（keyPrefix + **** + keySuffix） */
    private void copyToVO(ApiKey apiKey, ApiKeyVO vo) {
        vo.setId(apiKey.getId());
        vo.setName(apiKey.getName());
        vo.setAppId(apiKey.getAppId());
        vo.setKeyHint(apiKey.getKeyPrefix() + "****" + apiKey.getKeySuffix());
        vo.setStatus(apiKey.getStatus());
        vo.setExpiresAt(apiKey.getExpiresAt());
        vo.setLastUsedAt(apiKey.getLastUsedAt());
        vo.setCreateTime(apiKey.getCreateTime());
    }
}
