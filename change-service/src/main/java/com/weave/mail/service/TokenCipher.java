package com.weave.mail.service;

import com.weave.global.exception.BusinessException;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.exception.MailErrorCode;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * refresh token 암호화(AES-256-GCM)와 OAuth state 서명(HMAC-SHA256) — 같은 설정 키에서 용도별 키를 나눠 쓴다.
 * 저장 형식: Base64(IV 12바이트 || 암호문+태그). 토큰 원문은 로그로 남기지 않는다.
 */
@Component
public class TokenCipher {

    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final GmailProperties properties;
    private final SecureRandom random = new SecureRandom();

    public TokenCipher(GmailProperties properties) {
        this.properties = properties;
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(derive("enc"), "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + encrypted.length)
                    .put(iv).put(encrypted).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("토큰 암호화 실패", e);
        }
    }

    public String decrypt(String stored) {
        try {
            byte[] all = Base64.getDecoder().decode(stored);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(derive("enc"), "AES"),
                    new GCMParameterSpec(TAG_BITS, all, 0, IV_LENGTH));
            return new String(cipher.doFinal(all, IV_LENGTH, all.length - IV_LENGTH), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("토큰 복호화 실패 (키가 바뀌었거나 값이 손상됨)", e);
        }
    }

    /** OAuth state 서명 */
    public byte[] sign(byte[] payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(derive("state"), "HmacSHA256"));
            return mac.doFinal(payload);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("state 서명 실패", e);
        }
    }

    /** 설정 키에서 용도별 32바이트 키를 만든다 (HMAC-SHA256(master, purpose)) */
    private byte[] derive(String purpose) throws GeneralSecurityException {
        byte[] master = masterKey();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(master, "HmacSHA256"));
        return mac.doFinal(("weave-gmail-" + purpose).getBytes(StandardCharsets.UTF_8));
    }

    private byte[] masterKey() {
        String base64 = properties.tokenKeyBase64();
        if (!StringUtils.hasText(base64)) {
            throw new BusinessException(MailErrorCode.GMAIL_NOT_CONFIGURED);
        }
        byte[] key = Base64.getDecoder().decode(base64.trim());
        if (key.length != 32) {
            throw new IllegalStateException("app.gmail.token-key-base64는 32바이트여야 합니다.");
        }
        return key;
    }
}
