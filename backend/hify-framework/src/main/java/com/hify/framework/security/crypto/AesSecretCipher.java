package com.hify.framework.security.crypto;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 敏感字段对称加密器（AES-256-GCM）：用于「需要还原后使用」的密文，如 Provider 的 api_key
 * （平台要拿它调上游，不能只存哈希；对比 sys_api_key 只校验不还原、仅存哈希的设计）。
 *
 * <p>密文格式：Base64( 12 字节 IV ‖ GCM 密文 )，IV 随机、每次加密不同；
 * 密钥取自 {@code hify.crypto.secret}（环境变量 {@code HIFY_CRYPTO_SECRET} 覆盖），
 * 非 32 字节时经 SHA-256 派生为 AES-256 密钥；使用默认密钥启动时打 WARN 提醒更换。</p>
 *
 * <p>注意：更换密钥会使已加密字段无法解密，须同步重录；密钥绝不入日志。</p>
 */
@Slf4j
@Component
public class AesSecretCipher {

    /** 配置文件中的默认密钥（仅本地开发兜底；生产必须用环境变量覆盖） */
    private static final String DEFAULT_SECRET = "hify-default-secret-change-me!";

    private static final String ALGORITHM = "AES";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_LENGTH = 12;

    private final SecretKeySpec keySpec;
    private final SecureRandom secureRandom = new SecureRandom();

    public AesSecretCipher(@Value("${hify.crypto.secret:" + DEFAULT_SECRET + "}") String secret) {
        byte[] raw = secret.getBytes(StandardCharsets.UTF_8);
        this.keySpec = new SecretKeySpec(raw.length == 32 ? raw : sha256(raw), ALGORITHM);
        if (DEFAULT_SECRET.equals(secret)) {
            log.warn("hify.crypto.secret 未配置，正在使用默认密钥；生产环境请通过环境变量 HIFY_CRYPTO_SECRET 设置独立密钥");
        }
    }

    /** 加密：返回 Base64( IV ‖ 密文 )，可安全落库 */
    public String encrypt(String plaintext) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(IV_LENGTH + ciphertext.length)
                    .put(iv).put(ciphertext).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("敏感字段加密失败", e);
        }
    }

    /** 解密：还原明文；密文被篡改或密钥不符时抛 IllegalStateException */
    public String decrypt(String stored) {
        try {
            byte[] decoded = Base64.getDecoder().decode(stored);
            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(decoded, 0, iv, 0, IV_LENGTH);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            return new String(cipher.doFinal(decoded, IV_LENGTH, decoded.length - IV_LENGTH), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("敏感字段解密失败（密钥变更或数据损坏）", e);
        }
    }

    private byte[] sha256(byte[] input) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(input);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
