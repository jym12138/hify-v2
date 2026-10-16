package com.hify.workflow.service;

import com.hify.common.exception.BizException;
import com.hify.framework.security.SsrfGuard;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import com.hify.workflow.exception.WorkflowException;
import com.hify.workflow.exception.WorkflowNodeRetryableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HTTP 请求节点：向配置的地址发一次请求，把状态码与响应体交给下游。
 *
 * <p>配置（画布 {@code properties.config}）：{@code method}（GET/POST/PUT/PATCH/DELETE）、
 * {@code url}、{@code headers}（对象）、{@code body}（JSON 字符串）。变量已由引擎解析。</p>
 *
 * <p>输出：{@code {status, body}}。<b>4xx/5xx 不算节点失败</b>——错误码是调用方可能想判断的正常结果，
 * 所以这里关掉了 RestClient 的默认异常映射。于是「传输层故障」（连不上 / DNS / 读超时）才是这里唯一
 * 会抛异常的情形，也正因如此它值得重试（幂等方法才重试，见 {@code isIdempotent}）。</p>
 *
 * <h3>SSRF 防护（tech-solutions §2.10）</h3>
 * <ul>
 *   <li>{@link SsrfGuard} 按<b>解析后的 IP</b> 校验（十进制/十六进制写法绕不过去），可选域名白名单。</li>
 *   <li>{@code Redirect.NEVER}：<b>关键</b>。默认会跟随 302，攻击者用一台公网机器跳转到
 *       {@code http://169.254.169.254/} 就能拿到云元数据，绕开所有地址校验。</li>
 *   <li>连接 10s / 读取 30s 超时，响应体上限 1MB。</li>
 * </ul>
 * <p>残余风险：DNS 重绑定（校验用 IP 与连接时解析的 IP 可能不同）。MVP 用 {@code Redirect.NEVER}
 * + 白名单缓解；彻底解决需自建 socket 钉住 IP，列 P2。</p>
 */
@Slf4j
@Component
public class HttpNodeHandler implements WorkflowNodeHandler {

    /** 超时与响应上限的兜底默认值（可被 hify.workflow.http.* 覆盖） */
    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 10_000;
    private static final int DEFAULT_READ_TIMEOUT_MS = 30_000;
    private static final int DEFAULT_MAX_RESPONSE_BYTES = 1024 * 1024;

    private final List<String> allowedHosts;
    private final int maxResponseBytes;
    private final RestClient restClient;

    public HttpNodeHandler(
            @Value("${hify.workflow.http.allowed-hosts:}") List<String> allowedHosts,
            @Value("${hify.workflow.http.max-response-bytes:" + DEFAULT_MAX_RESPONSE_BYTES + "}") int maxResponseBytes,
            @Value("${hify.workflow.http.connect-timeout-ms:" + DEFAULT_CONNECT_TIMEOUT_MS + "}") int connectTimeoutMs,
            @Value("${hify.workflow.http.read-timeout-ms:" + DEFAULT_READ_TIMEOUT_MS + "}") int readTimeoutMs) {
        this.allowedHosts = allowedHosts;
        this.maxResponseBytes = maxResponseBytes;
        this.restClient = buildRestClient(connectTimeoutMs, readTimeoutMs);
    }

    @Override
    public String type() {
        return WorkflowNodeTypeEnum.HTTP.type();
    }

    @Override
    public Map<String, Object> execute(NodeExecutionContext context) {
        String url = asText(context.config().get("url"));
        if (!StringUtils.hasText(url)) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "HTTP 节点 " + context.nodeId() + " 未填写请求地址");
        }
        HttpMethod method = parseMethod(context);
        guardUrl(context.nodeId(), url);

        Map<String, Object> headers = asHeaders(context.config().get("headers"));
        String body = asText(context.config().get("body"));

        long startMs = System.currentTimeMillis();
        ResponseEntity<byte[]> response = send(method, url, headers, body);
        byte[] payload = response.getBody() == null ? new byte[0] : response.getBody();
        if (payload.length > maxResponseBytes) {
            throw new WorkflowException(WorkflowErrorCode.HTTP_URL_BLOCKED,
                    "HTTP 节点 " + context.nodeId() + " 的响应体超过上限 " + maxResponseBytes + " 字节");
        }
        String text = new String(payload, StandardCharsets.UTF_8);
        log.info("工作流 HTTP 请求: nodeId={}, method={}, url={}, status={}, 耗时={}ms",
                context.nodeId(), method, url, response.getStatusCode().value(), System.currentTimeMillis() - startMs);

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("status", response.getStatusCode().value());
        output.put("body", text);
        return output;
    }

    private ResponseEntity<byte[]> send(HttpMethod method, String url, Map<String, Object> headers, String body) {
        RestClient.RequestBodySpec spec = restClient.method(method).uri(url)
                .headers(httpHeaders -> headers.forEach((key, value) ->
                        httpHeaders.add(key, value == null ? "" : String.valueOf(value))));
        if (StringUtils.hasText(body)) {
            spec.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        try {
            // 全状态码都放行：错误码是节点的正常输出，不是异常
            return spec.retrieve().onStatus(status -> true, (request, response) -> {
            }).toEntity(byte[].class);
        } catch (RuntimeException e) {
            // 能走到这里的只有传输层故障（连不上 / DNS / 读超时），4xx/5xx 已被 onStatus 放行成正常输出，
            // 所以这个失败「换个时机可能就好了」，包成可重试类型。
            //
            // 只对幂等方法重试：POST 重试可能把请求重复提交给对方（下单、扣款之类），
            // 宁可失败也不制造重复副作用。
            if (!isIdempotent(method)) {
                throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                        "HTTP 请求失败: " + url + "（" + e.getMessage() + "）", e);
            }
            throw new WorkflowNodeRetryableException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "HTTP 请求失败: " + url + "（" + e.getMessage() + "）", e);
        }
    }

    /** 幂等方法才允许重试（GET/HEAD/PUT/DELETE 重复执行结果一致） */
    private boolean isIdempotent(HttpMethod method) {
        return method == HttpMethod.GET || method == HttpMethod.HEAD
                || method == HttpMethod.PUT || method == HttpMethod.DELETE;
    }

    /** 地址校验；SsrfGuard 抛的是框架级 BizException，这里转成工作流错误码 5010 */
    private void guardUrl(String nodeId, String url) {
        try {
            SsrfGuard.check(url, allowedHosts);
        } catch (BizException e) {
            throw new WorkflowException(WorkflowErrorCode.HTTP_URL_BLOCKED,
                    "HTTP 节点 " + nodeId + " 的目标地址不允许访问: " + e.getMessage(), e);
        }
    }

    private HttpMethod parseMethod(NodeExecutionContext context) {
        String raw = asText(context.config().get("method"));
        HttpMethod method = StringUtils.hasText(raw) ? HttpMethod.valueOf(raw.trim().toUpperCase()) : HttpMethod.GET;
        return method;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asHeaders(Object raw) {
        return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** 单个实例复用：JDK HttpClient 自带连接池，每次新建会丢掉连接复用并泄漏线程 */
    private RestClient buildRestClient(int connectTimeoutMs, int readTimeoutMs) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return RestClient.builder().requestFactory(requestFactory).build();
    }
}
