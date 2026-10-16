package com.hify.llm.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.framework.security.crypto.AesSecretCipher;
import com.hify.llm.domain.Model;
import com.hify.llm.domain.Provider;
import com.hify.llm.dto.request.LlmChatRequest;
import com.hify.llm.dto.request.LlmEmbeddingRequest;
import com.hify.llm.dto.request.LlmMessage;
import com.hify.llm.dto.request.ProviderCreateRequest;
import com.hify.llm.dto.request.ProviderQuery;
import com.hify.llm.dto.request.ProviderUpdateRequest;
import com.hify.llm.dto.response.ConnectionTestVO;
import com.hify.llm.dto.response.LlmEmbeddingResponse;
import com.hify.llm.dto.response.ProviderVO;
import com.hify.llm.enums.LlmErrorCode;
import com.hify.llm.enums.LlmModelTypeEnum;
import com.hify.llm.enums.LlmProviderTypeEnum;
import com.hify.llm.enums.LlmStatusEnum;
import com.hify.llm.exception.LlmException;
import com.hify.llm.mapper.ModelMapper;
import com.hify.llm.mapper.ProviderMapper;
import com.hify.llm.service.LlmClient;
import com.hify.llm.service.ProviderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 模型提供商管理业务实现。
 *
 * <p>安全约定：apiKey 经 {@link AesSecretCipher} 加密落库，需要调用上游时解密还原；
 * 出参只回掩码（****后 4 位），日志只打印提供商 id，严禁 Key 明文。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProviderServiceImpl extends ServiceImpl<ProviderMapper, Provider> implements ProviderService {

    /** 测试连接失败时，上游错误描述的最大回显长度（防超大 body 灌进弹窗） */
    private static final int MAX_ERROR_MESSAGE_LENGTH = 500;

    /** 探测用文本：一次最小真实调用，只验连通性，不消费生成额度 */
    private static final String PROBE_TEXT = "ping";

    /** 无模型可探测时退回的列表接口（非 OpenAI 兼容协议强制项，方舟/百炼等没有） */
    private static final String PROBE_MODELS_API = "GET /models";

    private final AesSecretCipher secretCipher;
    private final LlmClient llmClient;
    private final ModelMapper modelMapper;

    @Override
    public PageResult<ProviderVO> pageProviders(ProviderQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<Provider> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(query.getKeyword())) {
            wrapper.like(Provider::getName, query.getKeyword());
        }
        if (StringUtils.hasText(query.getStatus())) {
            wrapper.eq(Provider::getStatus, query.getStatus());
        }
        wrapper.orderByDesc(Provider::getCreateTime);

        Page<Provider> result = page(new Page<>(page, pageSize), wrapper);
        List<ProviderVO> list = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ProviderVO create(ProviderCreateRequest request) {
        Provider provider = new Provider();
        provider.setName(request.getName());
        provider.setProviderType(LlmProviderTypeEnum.OPENAI_COMPATIBLE.name());
        provider.setBaseUrl(normalizeBaseUrl(request.getBaseUrl()));
        provider.setApiKey(secretCipher.encrypt(request.getApiKey()));
        provider.setStatus(LlmStatusEnum.ENABLED.name());
        save(provider);

        log.info("创建模型提供商: id={}, name={}", provider.getId(), provider.getName());
        return toVO(provider);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ProviderVO update(Long id, ProviderUpdateRequest request) {
        Provider provider = getExisting(id);
        provider.setName(request.getName());
        provider.setBaseUrl(normalizeBaseUrl(request.getBaseUrl()));
        if (StringUtils.hasText(request.getApiKey())) {
            provider.setApiKey(secretCipher.encrypt(request.getApiKey()));
        }
        updateById(provider);
        return toVO(provider);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Provider provider = getExisting(id);
        long modelCount = modelMapper.selectCount(
                new LambdaQueryWrapper<Model>().eq(Model::getProviderId, id));
        if (modelCount > 0) {
            throw new LlmException(LlmErrorCode.PROVIDER_HAS_MODELS,
                    LlmErrorCode.PROVIDER_HAS_MODELS.getMessage() + "（共 " + modelCount + " 个）");
        }
        removeById(id);
        log.info("删除模型提供商: id={}, name={}", provider.getId(), provider.getName());
    }

    @Override
    public ConnectionTestVO testConnection(Long id) {
        Provider provider = getExisting(id);
        String plaintextKey = secretCipher.decrypt(provider.getApiKey());
        Model probeModel = pickProbeModel(id);
        // 失败时回显的探测目标；成功时 probeByModel 会补上维度等细节
        String probeTarget = probeModel == null ? PROBE_MODELS_API : describe(probeModel);

        long start = System.currentTimeMillis();
        try {
            probeTarget = probeModel == null
                    ? probeModelsApi(provider, plaintextKey)
                    : probeByModel(provider, plaintextKey, probeModel);
            long latency = System.currentTimeMillis() - start;
            log.info("测试连接成功: providerId={}, probe={}, latencyMs={}", id, probeTarget, latency);
            return new ConnectionTestVO(true, latency, null, null, probeTarget);
        } catch (LlmException e) {
            long latency = System.currentTimeMillis() - start;
            log.warn("测试连接失败: providerId={}, probe={}, code={}, message={}",
                    id, probeTarget, e.getErrorCode(), e.getMessage());
            return new ConnectionTestVO(false, latency, e.getErrorCode(), truncate(e.getMessage()), probeTarget);
        }
    }

    /**
     * 选探测模型：优先 EMBEDDING（向量化探测不产生生成费用），其次 CHAT；同类取 id 最小者，结果稳定。
     * 提供商下无启用模型时返回 null（此时退回 {@code GET /models} 探测）。
     */
    private Model pickProbeModel(Long providerId) {
        List<Model> models = modelMapper.selectList(new LambdaQueryWrapper<Model>()
                .eq(Model::getProviderId, providerId)
                .eq(Model::getStatus, LlmStatusEnum.ENABLED.name())
                .orderByAsc(Model::getId));
        return models.stream()
                .filter(m -> LlmModelTypeEnum.EMBEDDING.name().equals(m.getModelType()))
                .findFirst()
                .orElseGet(() -> models.stream()
                        .filter(m -> LlmModelTypeEnum.CHAT.name().equals(m.getModelType()))
                        .findFirst()
                        .orElse(null));
    }

    /**
     * 按模型类型实打实发一次最小请求（EMBEDDING 一条文本 / CHAT 一条 user 消息 + max_tokens=1）。
     *
     * <p>不用 {@code GET /models} 作主探测的原因：火山方舟（ark.cn-beijing.volces.com 的 /api/v3、
     * Agent Plan 的 /api/plan/v3）、阿里百炼兼容模式等只实现推理端点，没有 OpenAI 的模型列表接口，
     * 带正确 baseUrl 也会 404，会把「可用」误判成「不可用」。</p>
     *
     * @return 可回显的探测描述（EMBEDDING 附带返回维度）
     */
    private String probeByModel(Provider provider, String apiKey, Model model) {
        if (LlmModelTypeEnum.EMBEDDING.name().equals(model.getModelType())) {
            LlmEmbeddingResponse response = llmClient.embed(LlmEmbeddingRequest.builder()
                    .baseUrl(provider.getBaseUrl())
                    .apiKey(apiKey)
                    .model(model.getModelName())
                    .input(List.of(PROBE_TEXT))
                    .build());
            List<float[]> embeddings = response == null ? null : response.getEmbeddings();
            if (embeddings == null || embeddings.isEmpty() || embeddings.get(0) == null) {
                throw new LlmException(LlmErrorCode.RESPONSE_PARSE_ERROR, "向量化接口未返回向量");
            }
            // 维度回显给前端核对：与 kb_segment.embedding 维度不符会在文档入库时才报 4015
            return describe(model) + "，返回 " + embeddings.get(0).length + " 维";
        }

        llmClient.chat(LlmChatRequest.builder()
                .baseUrl(provider.getBaseUrl())
                .apiKey(apiKey)
                .model(model.getModelName())
                .messages(List.of(LlmMessage.user(PROBE_TEXT)))
                .maxTokens(1)
                .build());
        return describe(model);
    }

    /** 兜底探测：提供商下还没有模型时只能探列表接口（部分网关无此端点，故不作主探测） */
    private String probeModelsApi(Provider provider, String apiKey) {
        llmClient.listModels(provider.getBaseUrl(), apiKey);
        return PROBE_MODELS_API;
    }

    /** 探测目标的可读描述 */
    private String describe(Model model) {
        return "实测模型 " + model.getModelName() + "（" + model.getModelType() + "）";
    }

    /** 查提供商，不存在抛业务异常 */
    private Provider getExisting(Long id) {
        Provider provider = getById(id);
        if (provider == null) {
            throw new LlmException(LlmErrorCode.PROVIDER_NOT_FOUND, "模型提供商不存在: id=" + id);
        }
        return provider;
    }

    /** base_url 去尾斜杠（适配器拼接时自带前导 /） */
    private String normalizeBaseUrl(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    /** 截断错误描述 */
    private String truncate(String message) {
        if (message == null || message.length() <= MAX_ERROR_MESSAGE_LENGTH) {
            return message;
        }
        return message.substring(0, MAX_ERROR_MESSAGE_LENGTH) + "...";
    }

    /** 实体转 VO（解密取掩码；私有，不散落到别处） */
    private ProviderVO toVO(Provider provider) {
        ProviderVO vo = new ProviderVO();
        vo.setId(provider.getId());
        vo.setName(provider.getName());
        vo.setProviderType(provider.getProviderType());
        vo.setBaseUrl(provider.getBaseUrl());
        vo.setKeyHint(maskKey(secretCipher.decrypt(provider.getApiKey())));
        vo.setStatus(provider.getStatus());
        vo.setModelCount(modelMapper.selectCount(
                new LambdaQueryWrapper<Model>().eq(Model::getProviderId, provider.getId())));
        vo.setCreateTime(provider.getCreateTime());
        return vo;
    }

    /** 掩码：**** + 后 4 位 */
    private String maskKey(String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) {
            return "";
        }
        return "****" + plaintext.substring(Math.max(0, plaintext.length() - 4));
    }
}
