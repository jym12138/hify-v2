package com.hify.llm.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hify.llm.dto.request.LlmChatRequest;
import com.hify.llm.dto.request.LlmEmbeddingRequest;
import com.hify.llm.dto.request.LlmMessage;
import com.hify.llm.dto.response.LlmChatResponse;
import com.hify.llm.dto.response.LlmEmbeddingResponse;
import com.hify.llm.dto.response.LlmUsage;
import com.hify.llm.enums.LlmErrorCode;
import com.hify.llm.exception.LlmException;
import com.hify.llm.service.LlmClient;
import com.hify.llm.service.StreamCallback;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI 兼容适配器（JDK HttpClient，零新增依赖）：一个实现覆盖 DeepSeek/通义/Moonshot/内部网关，
 * 差异仅 baseUrl / apiKey / model（见 tech-solutions 1.3）。
 *
 * <p>流式读超时 300s、非流式 120s，均由 {@code HttpRequest.timeout} 控制。
 * 阻塞读，流式调用须在专用线程池（llmExecutor）上执行，不得占 Tomcat 线程。</p>
 */
@Slf4j
@Service
public class OpenAiCompatibleClient implements LlmClient {

    private static final String CHAT_PATH = "/chat/completions";
    private static final String EMBEDDING_PATH = "/embeddings";
    private static final String MODELS_PATH = "/models";
    private static final Duration STREAM_TIMEOUT = Duration.ofSeconds(300);
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(120);

    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OpenAiCompatibleClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Override
    public void streamChat(LlmChatRequest request, StreamCallback callback) {
        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(buildUrl(request.getBaseUrl(), CHAT_PATH)))
                .timeout(STREAM_TIMEOUT)
                .header("Authorization", "Bearer " + request.getApiKey())
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(buildChatBody(request, true)))
                .build();

        try {
            HttpResponse<InputStream> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                callback.onError(new LlmException(LlmErrorCode.HTTP_ERROR,
                        "HTTP " + response.statusCode() + ": " + readBody(response.body())));
                return;
            }
            if (!isEventStream(response)) {
                callback.onError(new LlmException(LlmErrorCode.RESPONSE_PARSE_ERROR,
                        "模型未返回 text/event-stream，无法流式解析"));
                return;
            }

            LlmUsage usage = new LlmUsage();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isBlank() || !line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).trim();
                    if ("[DONE]".equals(data)) {
                        break;
                    }
                    JsonNode node = objectMapper.readTree(data);
                    String content = node.path("choices").path(0).path("delta").path("content").asText(null);
                    if (content != null) {
                        callback.onToken(content);
                    }
                    fillUsage(node.path("usage"), usage);
                }
            }
            callback.onComplete(usage);
        } catch (IOException e) {
            callback.onError(new LlmException(LlmErrorCode.CONNECTION_ERROR, "模型连接失败", e));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            callback.onError(new LlmException(LlmErrorCode.STREAM_INTERRUPTED, "流式输出被中断", e));
        } catch (Exception e) {
            callback.onError(e);
        }
    }

    @Override
    public LlmChatResponse chat(LlmChatRequest request) {
        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(buildUrl(request.getBaseUrl(), CHAT_PATH)))
                .timeout(DEFAULT_TIMEOUT)
                .header("Authorization", "Bearer " + request.getApiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(buildChatBody(request, false)))
                .build();

        HttpResponse<String> response = send(httpRequest);
        JsonNode node = readJson(response.body());

        String content = node.path("choices").path(0).path("message").path("content").asText(null);
        String finishReason = node.path("choices").path(0).path("finish_reason").asText(null);
        LlmUsage usage = new LlmUsage();
        fillUsage(node.path("usage"), usage);

        return LlmChatResponse.builder()
                .content(content)
                .finishReason(finishReason)
                .usage(usage)
                .build();
    }

    @Override
    public LlmEmbeddingResponse embed(LlmEmbeddingRequest request) {
        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(buildUrl(request.getBaseUrl(), EMBEDDING_PATH)))
                .timeout(DEFAULT_TIMEOUT)
                .header("Authorization", "Bearer " + request.getApiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(buildEmbeddingBody(request)))
                .build();

        HttpResponse<String> response = send(httpRequest);
        JsonNode node = readJson(response.body());

        List<float[]> embeddings = new ArrayList<>();
        JsonNode dataArray = node.path("data");
        for (JsonNode item : dataArray) {
            JsonNode embeddingArray = item.path("embedding");
            float[] vector = new float[embeddingArray.size()];
            for (int i = 0; i < embeddingArray.size(); i++) {
                vector[i] = (float) embeddingArray.get(i).asDouble();
            }
            embeddings.add(vector);
        }

        return LlmEmbeddingResponse.builder()
                .embeddings(embeddings)
                .model(node.path("model").asText(null))
                .totalTokens(node.path("usage").path("total_tokens").asInt(0))
                .build();
    }

    @Override
    public List<String> listModels(String baseUrl, String apiKey) {
        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(buildUrl(baseUrl, MODELS_PATH)))
                .timeout(DEFAULT_TIMEOUT)
                .header("Authorization", "Bearer " + apiKey)
                .GET()
                .build();

        HttpResponse<String> response = send(httpRequest);
        JsonNode node = readJson(response.body());

        List<String> models = new ArrayList<>();
        for (JsonNode item : node.path("data")) {
            models.add(item.path("id").asText());
        }
        return models;
    }

    // ---------- 内部工具 ----------

    /** 同步发送并统一处理非 200 / 连接失败 / 中断 */
    private HttpResponse<String> send(HttpRequest httpRequest) {
        try {
            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.error("模型接口返回错误: status={}, body={}", response.statusCode(), response.body());
                throw new LlmException(LlmErrorCode.HTTP_ERROR,
                        "HTTP " + response.statusCode() + ": " + response.body(), response.statusCode());
            }
            return response;
        } catch (LlmException e) {
            throw e;
        } catch (IOException e) {
            throw new LlmException(LlmErrorCode.CONNECTION_ERROR, "模型连接失败", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException(LlmErrorCode.TIMEOUT, "模型调用被中断", e);
        }
    }

    private JsonNode readJson(String body) {
        try {
            return objectMapper.readTree(body);
        } catch (IOException e) {
            log.error("模型响应解析失败: {}", body);
            throw new LlmException(LlmErrorCode.RESPONSE_PARSE_ERROR, "模型响应解析失败", e);
        }
    }

    private String buildChatBody(LlmChatRequest request, boolean stream) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.getModel());
        body.put("messages", request.getMessages().stream()
                .map(m -> Map.of("role", m.role(), "content", m.content() == null ? "" : m.content()))
                .toList());
        if (request.getTemperature() != null) {
            body.put("temperature", request.getTemperature());
        }
        if (request.getMaxTokens() != null) {
            body.put("max_tokens", request.getMaxTokens());
        }
        body.put("stream", stream);
        if (stream) {
            body.put("stream_options", Map.of("include_usage", true));
        }
        return writeJson(body);
    }

    private String buildEmbeddingBody(LlmEmbeddingRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", request.getModel());
        body.put("input", request.getInput());
        return writeJson(body);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (IOException e) {
            throw new LlmException(LlmErrorCode.RESPONSE_PARSE_ERROR, "请求体序列化失败", e);
        }
    }

    private void fillUsage(JsonNode usageNode, LlmUsage usage) {
        if (usageNode == null || usageNode.isMissingNode() || usageNode.isNull()) {
            return;
        }
        if (usageNode.has("prompt_tokens")) {
            usage.setPromptTokens(usageNode.get("prompt_tokens").asLong());
        }
        if (usageNode.has("completion_tokens")) {
            usage.setCompletionTokens(usageNode.get("completion_tokens").asLong());
        }
        if (usageNode.has("total_tokens")) {
            usage.setTotalTokens(usageNode.get("total_tokens").asLong());
        }
    }

    private boolean isEventStream(HttpResponse<?> response) {
        return response.headers().firstValue("Content-Type")
                .map(ct -> ct.toLowerCase().contains("event-stream"))
                .orElse(false);
    }

    private String readBody(InputStream inputStream) {
        if (inputStream == null) {
            return "";
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            return reader.lines().limit(10).reduce((a, b) -> a + "\n" + b).orElse("");
        } catch (IOException e) {
            return "";
        }
    }

    private String buildUrl(String baseUrl, String path) {
        String base = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        return base + path;
    }
}
