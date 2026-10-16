package com.hify.mcp.service.impl;

import com.hify.framework.security.crypto.AesSecretCipher;
import com.hify.mcp.domain.McpServer;
import com.hify.mcp.dto.request.McpServerTestRequest;
import com.hify.mcp.mapper.McpToolMapper;
import com.hify.mcp.service.McpClient;
import com.hify.mcp.service.McpServerEndpoint;
import com.hify.mcp.service.McpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link McpServerServiceImpl#testConnection(McpServerTestRequest)} 的认证值来源判定。
 *
 * <p>这个方法是「同一字段两种形态」的典型陷阱：表单手填的认证值是<b>明文</b>，从库里读出来的
 * 是<b>AES 密文</b>，两者处理方式相反。曾经两种情况都按密文解密，导致「填了认证头、还没保存就
 * 点测试连接」必然抛异常——前端只看到「系统内部错误」，用户完全看不出是填错了什么。
 * 这里把三条路径都钉住，防止回归。</p>
 */
@ExtendWith(MockitoExtension.class)
class McpServerServiceImplTest {

    private static final String ENDPOINT = "https://mcp.tavily.com/mcp/";

    @Mock
    private McpClient mcpClient;

    @Mock
    private McpToolMapper toolMapper;

    private AesSecretCipher cipher;
    private McpServerServiceImpl service;

    @BeforeEach
    void setUp() {
        cipher = new AesSecretCipher("unit-test-secret");
        service = spy(new McpServerServiceImpl(cipher, mcpClient, toolMapper));
        when(mcpClient.handshake(any())).thenReturn(new McpSession("s-1", "2025-06-18", "tavily-mcp", "4.1.0"));
        when(mcpClient.listTools(any())).thenReturn(List.of());
    }

    @Test
    @DisplayName("试连未保存的配置：手填的认证头取值是明文，必须原样发出，不能被当成密文解密")
    void testConnectionSendsTypedHeaderValueAsPlaintext() {
        McpServerTestRequest request = headerRequest("Bearer tvly-dev-abc");
        request.setId(null);

        assertThat(service.testConnection(request).getSuccess()).isTrue();
        assertThat(capturedEndpoint().authHeaderValue()).isEqualTo("Bearer tvly-dev-abc");
    }

    @Test
    @DisplayName("试连已保存的服务器：表单留空时取库里那份密文，解密后再发")
    void testConnectionDecryptsStoredHeaderValueWhenFormIsBlank() {
        doReturn(storedServer(7L, "Bearer tvly-stored")).when(service).getById(7L);

        McpServerTestRequest request = headerRequest("   ");
        request.setId(7L);

        assertThat(service.testConnection(request).getSuccess()).isTrue();
        assertThat(capturedEndpoint().authHeaderValue()).isEqualTo("Bearer tvly-stored");
    }

    @Test
    @DisplayName("编辑态改了认证值：手填的明文优先于库里那份，避免「测的是旧的」")
    void testConnectionPrefersTypedValueOverStored() {
        doReturn(storedServer(7L, "Bearer tvly-stored")).when(service).getById(7L);

        McpServerTestRequest request = headerRequest("Bearer tvly-new");
        request.setId(7L);

        assertThat(service.testConnection(request).getSuccess()).isTrue();
        assertThat(capturedEndpoint().authHeaderValue()).isEqualTo("Bearer tvly-new");
    }

    @Test
    @DisplayName("认证方式为无认证：即使填了认证值也不带出去")
    void testConnectionDropsHeaderValueWhenAuthTypeIsNone() {
        McpServerTestRequest request = headerRequest("Bearer tvly-dev-abc");
        request.setAuthType("NONE");

        assertThat(service.testConnection(request).getSuccess()).isTrue();
        assertThat(capturedEndpoint().authHeaderValue()).isNull();
    }

    // ---------- 辅助 ----------

    private static McpServerTestRequest headerRequest(String authHeaderValue) {
        McpServerTestRequest request = new McpServerTestRequest();
        request.setEndpointUrl(ENDPOINT);
        request.setAuthType("HEADER");
        request.setAuthHeaderName("Authorization");
        request.setAuthHeaderValue(authHeaderValue);
        return request;
    }

    /** 库里那份一定是密文——只有加密后的值才会落库 */
    private McpServer storedServer(Long id, String plaintextAuthValue) {
        McpServer server = new McpServer();
        server.setId(id);
        server.setName("Tavily");
        server.setEndpointUrl(ENDPOINT);
        server.setAuthType("HEADER");
        server.setAuthHeaderName("Authorization");
        server.setAuthHeaderValue(cipher.encrypt(plaintextAuthValue));
        return server;
    }

    private McpServerEndpoint capturedEndpoint() {
        ArgumentCaptor<McpServerEndpoint> captor = ArgumentCaptor.forClass(McpServerEndpoint.class);
        verify(mcpClient).handshake(captor.capture());
        return captor.getValue();
    }
}
