package com.hify.framework.security;

import com.hify.common.exception.BizException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SSRF 防护。全部用 IP 字面量，不依赖 DNS（除 localhost 走 hosts 文件），因此可离线跑。
 */
class SsrfGuardTest {

    /** 公网地址：93.184.216.34 是 example.com 的 IPv4 字面量，不需要解析 */
    private static final String PUBLIC_URL = "http://93.184.216.34/";

    @Test
    @DisplayName("放行公网地址")
    void allowsPublicAddress() {
        assertThatCode(() -> SsrfGuard.check(PUBLIC_URL)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("拦截环回地址与 localhost")
    void blocksLoopback() {
        assertBlocked("http://127.0.0.1/");
        assertBlocked("http://127.1.2.3/");
        assertBlocked("http://localhost/");
        assertBlocked("http://[::1]/");
    }

    @Test
    @DisplayName("拦截十进制 / 十六进制写法的环回地址（两种写法靠不同机制，都是 fail-closed）")
    void blocksObfuscatedLoopback() {
        // 实测两条路径不同，断言各自的具体原因，别让其中一个以后悄悄退化成假防护：
        //   2130706433 —— URI 能解析出 host，由 getAllByName 归一化成 127.0.0.1 后被「内网」判定拦下
        //   0x7f.1     —— URI 认为它不是合法 IPv4（末段为数字的域会与 IPv4 消歧）→ host 为 null → 非法 URL
        assertThatThrownBy(() -> SsrfGuard.check("http://2130706433/"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("内网");
        assertThatThrownBy(() -> SsrfGuard.check("http://0x7f.1/"))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("缺少主机名");
    }

    @Test
    @DisplayName("拦截内网段")
    void blocksPrivateRanges() {
        assertBlocked("http://10.0.0.1/");
        assertBlocked("http://172.16.0.1/");
        assertBlocked("http://172.31.255.254/");
        assertBlocked("http://192.168.1.1/");
    }

    @Test
    @DisplayName("拦截云元数据地址（169.254.169.254 是 SSRF 的头号目标）")
    void blocksCloudMetadata() {
        assertBlocked("http://169.254.169.254/latest/meta-data/");
    }

    @Test
    @DisplayName("拦截 CGNAT 与保留段")
    void blocksCgnatAndReserved() {
        assertBlocked("http://100.64.0.1/");
        assertBlocked("http://0.0.0.0/");
        assertBlocked("http://240.0.0.1/");
        assertBlocked("http://198.18.0.1/");
    }

    @Test
    @DisplayName("拦截 IPv4-mapped IPv6 与 NAT64 里藏的内网地址")
    void blocksEmbeddedIpv4() {
        // 这三种能过 URI 解析、拿到非空 host，靠的是 unwrap 拆出内嵌 IPv4 后判定，
        // 所以断言「内网」而不是泛泛的「被拒」
        assertEmbeddedIpv4Blocked("http://[::ffff:127.0.0.1]/");
        assertEmbeddedIpv4Blocked("http://[::ffff:169.254.169.254]/");
        assertEmbeddedIpv4Blocked("http://[64:ff9b::127.0.0.1]/");
    }

    private void assertEmbeddedIpv4Blocked(String url) {
        assertThatThrownBy(() -> SsrfGuard.check(url))
                .as("应作为内网地址拦截: %s", url)
                .isInstanceOf(BizException.class)
                .hasMessageContaining("内网");
    }

    @Test
    @DisplayName("拦截 IPv6 唯一本地地址")
    void blocksIpv6UniqueLocal() {
        assertBlocked("http://[fd00::1]/");
        assertBlocked("http://[fc00::1]/");
    }

    @Test
    @DisplayName("拒绝非 http/https 协议")
    void rejectsOtherSchemes() {
        assertBlocked("ftp://93.184.216.34/");
        assertBlocked("file:///etc/passwd");
        assertBlocked("gopher://93.184.216.34/");
    }

    @Test
    @DisplayName("拒绝带用户名密码的 URL")
    void rejectsUserInfo() {
        assertBlocked("http://user:pass@93.184.216.34/");
    }

    @Test
    @DisplayName("域名白名单：命中放行，未命中拦截")
    void enforcesHostWhitelist() {
        assertThatCode(() -> SsrfGuard.check(PUBLIC_URL, List.of("93.184.216.34")))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> SsrfGuard.check(PUBLIC_URL, List.of("api.example.com")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("白名单");
    }

    @Test
    @DisplayName("白名单不能成为访问内网的跳板：白名单内的环回地址仍然被拦")
    void whitelistCannotBypassAddressCheck() {
        assertThatThrownBy(() -> SsrfGuard.check("http://127.0.0.1/", List.of("127.0.0.1")))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("内网");
    }

    @Test
    @DisplayName("白名单后缀写法 .example.com 匹配子域")
    void supportsDomainSuffixWhitelist() {
        // 用 IP 字面量规避 DNS：后缀写法只做字符串匹配，解析仍走公网地址
        assertThatCode(() -> SsrfGuard.check(PUBLIC_URL, List.of(".216.34")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("空白名单等于不启用")
    void emptyWhitelistMeansDisabled() {
        assertThatCode(() -> SsrfGuard.check(PUBLIC_URL, List.of())).doesNotThrowAnyException();
        assertThatCode(() -> SsrfGuard.check(PUBLIC_URL, null)).doesNotThrowAnyException();
    }

    private void assertBlocked(String url) {
        assertThatThrownBy(() -> SsrfGuard.check(url))
                .as("应拦截: %s", url)
                .isInstanceOf(BizException.class);
    }
}
