package com.hify.llm.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.framework.security.crypto.AesSecretCipher;
import com.hify.llm.domain.Model;
import com.hify.llm.domain.Provider;
import com.hify.llm.dto.request.ModelCreateRequest;
import com.hify.llm.dto.request.ModelQuery;
import com.hify.llm.dto.request.ModelUpdateRequest;
import com.hify.llm.dto.response.ModelVO;
import com.hify.llm.enums.LlmErrorCode;
import com.hify.llm.enums.LlmModelTypeEnum;
import com.hify.llm.enums.LlmStatusEnum;
import com.hify.llm.exception.LlmException;
import com.hify.llm.mapper.ModelMapper;
import com.hify.llm.mapper.ProviderMapper;
import com.hify.llm.service.LlmChatEndpoint;
import com.hify.llm.service.LlmEmbeddingEndpoint;
import com.hify.llm.service.ModelService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.List;

/**
 * 模型管理业务实现。
 *
 * <p>单价口径：API / 页面统一按「元/百万 token」交互（与厂商报价单一致），DB 始终存
 * 「元/token」——与 {@code llm_call_log} 价格快照同口径，成本计算（{@code calcCost}）
 * 因此无需任何改动。换算只在 create / update（入）与 toVO（出）两处边界进行。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ModelServiceImpl extends ServiceImpl<ModelMapper, Model> implements ModelService {

    /**
     * 单价换算因子。1e6 = 2^6×5^6，任何有限小数除以它都精确终止，{@code divide} 不需要舍入模式。
     */
    private static final BigDecimal PRICE_PER_MILLION = new BigDecimal("1000000");

    private final ProviderMapper providerMapper;
    private final AesSecretCipher secretCipher;

    @Override
    public PageResult<ModelVO> pageModels(ModelQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<Model> wrapper = new LambdaQueryWrapper<>();
        if (query.getProviderId() != null) {
            wrapper.eq(Model::getProviderId, query.getProviderId());
        }
        if (StringUtils.hasText(query.getKeyword())) {
            wrapper.and(w -> w.like(Model::getName, query.getKeyword())
                    .or()
                    .like(Model::getModelName, query.getKeyword()));
        }
        if (StringUtils.hasText(query.getModelType())) {
            wrapper.eq(Model::getModelType, query.getModelType());
        }
        if (StringUtils.hasText(query.getStatus())) {
            wrapper.eq(Model::getStatus, query.getStatus());
        }
        wrapper.orderByDesc(Model::getCreateTime);

        Page<Model> result = page(new Page<>(page, pageSize), wrapper);
        List<ModelVO> list = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public ModelVO getById(Long id) {
        if (id == null) {
            return null;
        }
        Model model = super.getById(id);
        return model == null ? null : toVO(model);
    }

    @Override
    public LlmChatEndpoint resolveChatEndpoint(Long modelId) {
        Model model = super.getById(modelId);
        if (model == null) {
            throw new LlmException(LlmErrorCode.MODEL_NOT_FOUND, "模型不存在: id=" + modelId);
        }
        if (!LlmStatusEnum.ENABLED.name().equals(model.getStatus())) {
            throw new LlmException(LlmErrorCode.MODEL_NOT_FOUND, "模型已停用: id=" + modelId);
        }
        if (!LlmModelTypeEnum.CHAT.name().equals(model.getModelType())) {
            throw new LlmException(LlmErrorCode.MODEL_TYPE_INVALID, "模型类型不符: id=" + modelId);
        }
        Provider provider = providerMapper.selectById(model.getProviderId());
        if (provider == null || !LlmStatusEnum.ENABLED.name().equals(provider.getStatus())) {
            throw new LlmException(LlmErrorCode.PROVIDER_NOT_FOUND, "模型提供商不存在或已停用: id=" + model.getProviderId());
        }
        // 解密还原明文 Key 仅供服务端调用上游；严禁入日志/出参
        String plaintextKey = secretCipher.decrypt(provider.getApiKey());
        return new LlmChatEndpoint(model.getId(), provider.getId(), model.getModelName(),
                provider.getBaseUrl(), plaintextKey, model.getInputUnitPrice(), model.getOutputUnitPrice());
    }

    @Override
    public LlmEmbeddingEndpoint resolveEmbeddingEndpoint(Long modelId) {
        Model model = super.getById(modelId);
        if (model == null) {
            throw new LlmException(LlmErrorCode.MODEL_NOT_FOUND, "模型不存在: id=" + modelId);
        }
        if (!LlmStatusEnum.ENABLED.name().equals(model.getStatus())) {
            throw new LlmException(LlmErrorCode.MODEL_NOT_FOUND, "模型已停用: id=" + modelId);
        }
        if (!LlmModelTypeEnum.EMBEDDING.name().equals(model.getModelType())) {
            throw new LlmException(LlmErrorCode.MODEL_TYPE_INVALID, "模型类型不是 EMBEDDING: id=" + modelId);
        }
        Provider provider = providerMapper.selectById(model.getProviderId());
        if (provider == null || !LlmStatusEnum.ENABLED.name().equals(provider.getStatus())) {
            throw new LlmException(LlmErrorCode.PROVIDER_NOT_FOUND, "模型提供商不存在或已停用: id=" + model.getProviderId());
        }
        // 解密还原明文 Key 仅供服务端调用上游；严禁入日志/出参
        String plaintextKey = secretCipher.decrypt(provider.getApiKey());
        return new LlmEmbeddingEndpoint(model.getId(), provider.getId(), model.getModelName(),
                provider.getBaseUrl(), plaintextKey, model.getInputUnitPrice());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ModelVO create(ModelCreateRequest request) {
        checkProviderExists(request.getProviderId());

        Model model = new Model();
        model.setProviderId(request.getProviderId());
        model.setName(request.getName());
        model.setModelName(request.getModelName());
        model.setModelType(request.getModelType());
        model.setContextWindow(request.getContextWindow());
        model.setInputUnitPrice(toPerToken(request.getInputUnitPrice()));
        model.setOutputUnitPrice(toPerToken(request.getOutputUnitPrice()));
        model.setStatus(LlmStatusEnum.ENABLED.name());
        save(model);

        log.info("创建模型: id={}, name={}, modelName={}, type={}",
                model.getId(), model.getName(), model.getModelName(), model.getModelType());
        return toVO(model);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ModelVO update(Long id, ModelUpdateRequest request) {
        Model model = getExisting(id);
        model.setName(request.getName());
        model.setModelName(request.getModelName());
        model.setModelType(request.getModelType());
        model.setContextWindow(request.getContextWindow());
        model.setInputUnitPrice(toPerToken(request.getInputUnitPrice()));
        model.setOutputUnitPrice(toPerToken(request.getOutputUnitPrice()));
        updateById(model);
        return toVO(model);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Model model = getExisting(id);
        removeById(id);
        log.info("删除模型: id={}, name={}", model.getId(), model.getName());
    }

    /** 校验提供商存在 */
    private void checkProviderExists(Long providerId) {
        Provider provider = providerMapper.selectById(providerId);
        if (provider == null) {
            throw new LlmException(LlmErrorCode.PROVIDER_NOT_FOUND, "模型提供商不存在: id=" + providerId);
        }
    }

    /** 查模型，不存在抛业务异常 */
    private Model getExisting(Long id) {
        Model model = super.getById(id);
        if (model == null) {
            throw new LlmException(LlmErrorCode.MODEL_NOT_FOUND, "模型不存在: id=" + id);
        }
        return model;
    }

    /** 实体转 VO（私有，不散落到别处）；单价换算成元/百万 token 出参 */
    private ModelVO toVO(Model model) {
        ModelVO vo = new ModelVO();
        vo.setId(model.getId());
        vo.setProviderId(model.getProviderId());
        vo.setName(model.getName());
        vo.setModelName(model.getModelName());
        vo.setModelType(model.getModelType());
        vo.setContextWindow(model.getContextWindow());
        vo.setInputUnitPrice(toPerMillion(model.getInputUnitPrice()));
        vo.setOutputUnitPrice(toPerMillion(model.getOutputUnitPrice()));
        vo.setStatus(model.getStatus());
        vo.setCreateTime(model.getCreateTime());
        return vo;
    }

    /** 元/百万 token（入参）→ 元/token（DB 存储口径） */
    private static BigDecimal toPerToken(BigDecimal perMillion) {
        return perMillion == null ? null : perMillion.divide(PRICE_PER_MILLION);
    }

    /** 元/token（DB 存储口径）→ 元/百万 token（出参展示） */
    private static BigDecimal toPerMillion(BigDecimal perToken) {
        return perToken == null ? null : perToken.multiply(PRICE_PER_MILLION);
    }
}
