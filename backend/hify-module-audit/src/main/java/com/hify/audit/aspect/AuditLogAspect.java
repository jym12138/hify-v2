package com.hify.audit.aspect;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hify.audit.domain.AuditLoginLog;
import com.hify.audit.domain.AuditOperationLog;
import com.hify.audit.service.AuditLogService;
import com.hify.audit.util.ParamMasker;
import com.hify.framework.log.Log;
import com.hify.framework.log.LogType;
import com.hify.framework.log.TraceIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.validation.Errors;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.security.Principal;
import java.time.LocalDateTime;

/**
 * {@link Log} 注解切面：在 Controller 写方法前后抓上下文，落 audit_operation_log / audit_login_log。
 *
 * <p>三个刻意的设计决定：</p>
 * <ul>
 *   <li><b>同步写</b>——审计的意义在于不丢，内部系统多一次单行 insert 的毫秒级开销可接受；
 *       且落库异常只打 error 日志，<b>绝不影响业务方法的结果</b>。</li>
 *   <li><b>切面在 Controller 层</b>——业务事务在 service 层，方法正常返回即事务已提交；
 *       异常路径同样进 finally，因此<b>登录失败也能留痕</b>（username 从入参回显）。</li>
 *   <li><b>参数/结果全量过 {@link ParamMasker}</b>——密码、API Key、token 类字段整体替换为 ***，
 *       登录接口返回体里的 token 一样被抹掉。</li>
 * </ul>
 */
@Aspect
@Component
@RequiredArgsConstructor
@Slf4j
public class AuditLogAspect {

    /** params / result 列的截断上限（PG text 无长度限制，截断防暴仓） */
    private static final int PARAMS_MAX_CHARS = 2000;
    private static final int TEXT_MAX_CHARS = 500;

    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    @Around("@annotation(logAnn)")
    public Object around(ProceedingJoinPoint pjp, Log logAnn) throws Throwable {
        long startAt = System.currentTimeMillis();
        Throwable failure = null;
        Object returnValue = null;
        try {
            returnValue = pjp.proceed();
            return returnValue;
        } catch (Throwable t) {
            failure = t;
            throw t;
        } finally {
            try {
                record(pjp, logAnn, System.currentTimeMillis() - startAt, failure, returnValue);
            } catch (Exception e) {
                // 审计是旁路：落库失败只打日志，业务结果已经确定，绝不回滚/改写
                log.error("[audit] 审计落库失败 action={}", logAnn.value(), e);
            }
        }
    }

    private void record(ProceedingJoinPoint pjp, Log logAnn, long latencyMs, Throwable failure,
                        Object returnValue) {
        HttpServletRequest request = currentRequest();
        JsonNode argsTree = serializeArgs(pjp);
        String username = resolveUsername(argsTree);

        if (logAnn.type() == LogType.LOGIN) {
            AuditLoginLog loginLog = new AuditLoginLog();
            loginLog.setUserId(currentUserId());
            loginLog.setUsername(username);
            loginLog.setLoginType("PASSWORD");
            loginLog.setStatus(failure == null ? "SUCCESS" : "FAILED");
            loginLog.setIp(clientIp(request));
            loginLog.setUserAgent(userAgent(request));
            loginLog.setMessage(failure == null ? null : truncate(failure.getMessage(), TEXT_MAX_CHARS));
            loginLog.setCreateTime(LocalDateTime.now());
            auditLogService.recordLogin(loginLog);
            return;
        }

        AuditOperationLog opLog = new AuditOperationLog();
        opLog.setUserId(currentUserId());
        opLog.setUsername(username);
        int dot = logAnn.value().indexOf('.');
        opLog.setModule(dot > 0 ? logAnn.value().substring(0, dot) : logAnn.value());
        opLog.setAction(logAnn.value());
        opLog.setMethod(request == null ? null : request.getMethod());
        opLog.setPath(request == null ? null : request.getRequestURI());
        opLog.setParams(truncate(argsTree == null ? null : argsTree.toString(), PARAMS_MAX_CHARS));
        opLog.setResult(resultSummary(failure, returnValue));
        opLog.setStatus(failure == null ? "SUCCESS" : "FAILED");
        opLog.setIp(clientIp(request));
        opLog.setUserAgent(userAgent(request));
        opLog.setLatencyMs((int) latencyMs);
        opLog.setTraceId(MDC.get(TraceIdFilter.MDC_KEY));
        opLog.setCreateTime(LocalDateTime.now());
        auditLogService.recordOperation(opLog);
    }

    /** 当前请求（异步/非 HTTP 上下文返回 null，字段留空） */
    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }

    /**
     * 序列化方法入参为一棵 JSON 数组树（按形参位置），并脱敏。
     *
     * <p>MultipartFile 只留文件名+大小（文件内容不入审计）；Spring MVC 基础设施参数
     * （BindingResult / Request / Response / Principal）跳过。</p>
     */
    private JsonNode serializeArgs(ProceedingJoinPoint pjp) {
        ArrayNode arr = objectMapper.createArrayNode();
        Object[] args = pjp.getArgs();
        for (Object arg : args) {
            if (arg == null) {
                arr.addNull();
            } else if (arg instanceof MultipartFile file) {
                ObjectNode fileNode = objectMapper.createObjectNode();
                fileNode.put("_file", file.getOriginalFilename());
                fileNode.put("size", file.getSize());
                arr.add(fileNode);
            } else if (isInfrastructureArg(arg)) {
                // 不记录：框架内部参数，对审计无意义
            } else {
                arr.add(ParamMasker.mask(objectMapper.valueToTree(arg)));
            }
        }
        return arr;
    }

    private boolean isInfrastructureArg(Object arg) {
        return arg instanceof Errors
                || arg instanceof HttpServletRequest
                || arg instanceof HttpServletResponse
                || arg instanceof Principal;
    }

    /**
     * 用户名解析：优先 sa-token Token-Session（登录成功后由 AuthServiceImpl 写入）；
     * 登录失败没有会话，回退去入参里找第一个 username 字段（LoginRequest 等）。
     */
    private String resolveUsername(JsonNode argsTree) {
        try {
            if (StpUtil.isLogin()) {
                Object sessionUsername = StpUtil.getSession().get("username");
                if (sessionUsername != null) {
                    return sessionUsername.toString();
                }
            }
        } catch (Exception ignored) {
            // 无登录态 / 会话异常：走入参回显
        }
        if (argsTree instanceof ArrayNode arr) {
            for (JsonNode arg : arr) {
                if (arg instanceof ObjectNode obj && obj.hasNonNull("username")) {
                    return obj.get("username").asText();
                }
            }
        }
        return null;
    }

    private Long currentUserId() {
        try {
            return StpUtil.isLogin() ? StpUtil.getLoginIdAsLong() : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 结果摘要：失败为异常消息；成功为脱敏后的返回体（截断）。 */
    private String resultSummary(Throwable failure, Object returnValue) {
        if (failure != null) {
            return truncate(failure.getMessage(), TEXT_MAX_CHARS);
        }
        if (returnValue == null) {
            return null;
        }
        try {
            return truncate(ParamMasker.mask(objectMapper.valueToTree(returnValue)).toString(), TEXT_MAX_CHARS);
        } catch (Exception e) {
            return null; // 返回体序列化失败不是大事，摘要留空
        }
    }

    private String clientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private String userAgent(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        return truncate(request.getHeader("User-Agent"), TEXT_MAX_CHARS);
    }

    private String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max) + "…(truncated)";
    }
}
