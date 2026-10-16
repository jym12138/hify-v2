package com.hify.framework.sse;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;

/**
 * SseEmitter 发送辅助：统一事件构建、安全发送、结束清理（见 tech-solutions 1.5/1.6）。
 *
 * <p>客户端断连时 {@code send} 抛 IOException，这里吞掉并返回 false，调用方据此停止发送并取消上游流，
 * 避免线程泄漏与 token 浪费。</p>
 */
public final class SseEmitterHelper {

    private SseEmitterHelper() {
    }

    /** 创建永不超时的 emitter（0 = 无超时；外部 LLM 读超时由 HttpClient 控制） */
    public static SseEmitter createEmitter() {
        return new SseEmitter(0L);
    }

    /**
     * 发送一个事件。
     *
     * @return true 发送成功；false 客户端已断连（调用方应停止后续发送并清理上游）
     */
    public static boolean send(SseEmitter emitter, SseEvent event) {
        try {
            SseEmitter.SseEventBuilder builder = SseEmitter.event().name(event.event());
            if (event.data() != null) {
                builder.data(event.data());
            }
            emitter.send(builder);
            return true;
        } catch (IOException | IllegalStateException e) {
            return false;
        }
    }

    /**
     * 发送一段「裸数据」帧（不带 event 名）：OpenAI 兼容开放接口用
     * （其协议是 {@code data: {...}} 帧 + {@code data: [DONE]} 收尾，与内部 {@link SseEvent} 协议不同）。
     *
     * <p>对象交给 Jackson 序列化（保证 UTF-8 与转义），字符串按原文写出（用于 {@code [DONE]}）。</p>
     *
     * @return true 发送成功；false 客户端已断连
     */
    public static boolean sendData(SseEmitter emitter, Object data) {
        try {
            emitter.send(SseEmitter.event().data(data));
            return true;
        } catch (IOException | IllegalStateException e) {
            return false;
        }
    }

    /** 正常结束（幂等，重复调用不抛异常） */
    public static void complete(SseEmitter emitter) {
        try {
            emitter.complete();
        } catch (IllegalStateException ignored) {
            // 已结束/已出错，忽略
        }
    }

    /** 异常结束（幂等） */
    public static void completeWithError(SseEmitter emitter, Throwable t) {
        try {
            emitter.completeWithError(t);
        } catch (IllegalStateException ignored) {
            // 已结束/已出错，忽略
        }
    }
}
