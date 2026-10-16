package com.hify.framework.security;

import com.hify.common.enums.ErrorCode;
import com.hify.common.exception.BizException;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Collection;

/**
 * SSRF 防护：校验目标 URL 不允许指向内网 / 环回 / 链路本地等地址（见 tech-solutions 2.10）。
 *
 * <p>用于工作流 HTTP 节点等由用户配置目标地址的场景。拒绝规则：
 * 环回（127.x、::1）、站点本地（10/8、172.16-31/16、192.168/16）、链路本地（169.254/16、fe80::/10）、
 * 未指定（0.0.0.0、::）、组播、CGNAT（100.64/10）、IPv6 唯一本地（fc00::/7）、保留段
 * （0/8、192.0.0.0/24、TEST-NET、198.18/15、240/4）。</p>
 *
 * <p><b>按解析后的 IP 判定</b>：拿到 host 后用 {@link InetAddress#getAllByName} 解析出<b>全部</b>地址
 * 逐个校验，而不是做字符串匹配。IPv4-mapped IPv6（{@code ::ffff:127.0.0.1}）与 NAT64
 * （{@code 64:ff9b::127.0.0.1}）会先拆出内嵌的 IPv4 再判。</p>
 *
 * <p>非规范 IPv4 写法靠两条路径兜住，都是 fail-closed：{@code http://2130706433/} 由 {@code URI} 解析出
 * host 后经 {@code getAllByName} 归一化成 {@code 127.0.0.1}，被地址判定拦下；{@code http://0x7f.1/}
 * 则连 host 都解析不出（{@code URI} 对末段为数字的域会与 IPv4 消歧，返回 null），按非法 URL 拒绝。
 * 后者依赖 {@code URI} 的严格解析——若将来换成宽松解析器，必须补上归一化。
 * {@code SsrfGuardTest} 对两种写法分别断言了拒绝原因，退化成假防护时会红。</p>
 *
 * <p>局限：本校验解析一次 DNS，与后续实际连接之间仍存在 DNS 重绑定窗口（TOCTOU）。
 * 调用方须同时禁用重定向跟随（302 到内网是最常见的绕过路径）。更严格方案
 * （解析后固定 IP 连接）放 P2。</p>
 */
public final class SsrfGuard {

    /** IPv4-mapped IPv6 前缀 ::ffff:0:0/96 */
    private static final byte[] IPV4_MAPPED_PREFIX = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xff, (byte) 0xff};

    /** NAT64 前缀 64:ff9b::/96 */
    private static final byte[] NAT64_PREFIX = {0x00, 0x64, (byte) 0xff, (byte) 0x9b, 0, 0, 0, 0, 0, 0, 0, 0};

    private SsrfGuard() {
    }

    /** 校验 URL 是否安全（不启用域名白名单）；不安全抛 BizException(FORBIDDEN) */
    public static void check(String url) {
        check(url, null);
    }

    /**
     * 校验 URL 是否安全；不安全抛 BizException(FORBIDDEN)。
     *
     * @param allowedHosts 域名白名单（空/null = 不启用）。启用时只有白名单内的主机可通过，
     *                     且<b>仍然</b>要走内网地址校验——白名单不能成为访问内网的跳板。
     */
    public static void check(String url, Collection<String> allowedHosts) {
        URI uri = parse(url);
        String host = uri.getHost();
        if (host == null) {
            throw new BizException(ErrorCode.FORBIDDEN, "非法 URL，缺少主机名");
        }
        if (uri.getUserInfo() != null) {
            // http://user@host/ 这类写法容易混淆真实主机，直接拒绝
            throw new BizException(ErrorCode.FORBIDDEN, "URL 不允许携带用户名密码: " + host);
        }
        if (allowedHosts != null && !allowedHosts.isEmpty() && !isHostAllowed(host, allowedHosts)) {
            throw new BizException(ErrorCode.FORBIDDEN, "目标域名不在白名单内: " + host);
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException e) {
            throw new BizException(ErrorCode.FORBIDDEN, "域名解析失败: " + host);
        }

        for (InetAddress addr : addresses) {
            if (isForbidden(unwrap(addr))) {
                throw new BizException(ErrorCode.FORBIDDEN, "禁止访问内网或本机地址: " + host);
            }
        }
    }

    /** 白名单匹配：精确主机名或 {@code .} 前缀的域名后缀（{@code .example.com} 匹配 api.example.com） */
    private static boolean isHostAllowed(String host, Collection<String> allowedHosts) {
        String lowerHost = host.toLowerCase();
        for (String allowed : allowedHosts) {
            if (allowed == null || allowed.isBlank()) {
                continue;
            }
            String pattern = allowed.trim().toLowerCase();
            if (pattern.startsWith(".")) {
                if (lowerHost.endsWith(pattern) || lowerHost.equals(pattern.substring(1))) {
                    return true;
                }
            } else if (lowerHost.equals(pattern)) {
                return true;
            }
        }
        return false;
    }

    /** 拆掉 IPv4-mapped / NAT64 外壳，取出内嵌的 IPv4 地址再判定（否则 127.0.0.1 会伪装成公网 IPv6） */
    private static InetAddress unwrap(InetAddress addr) {
        byte[] b = addr.getAddress();
        if (b.length != 16) {
            return addr;
        }
        if (startsWith(b, IPV4_MAPPED_PREFIX) || startsWith(b, NAT64_PREFIX)) {
            byte[] v4 = {b[12], b[13], b[14], b[15]};
            try {
                return InetAddress.getByAddress(v4);
            } catch (UnknownHostException e) {
                // 4 字节数组不可能解析失败；真发生了就按原地址继续判定（更保守）
                return addr;
            }
        }
        return addr;
    }

    private static boolean startsWith(byte[] address, byte[] prefix) {
        for (int i = 0; i < prefix.length; i++) {
            if (address[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /** 是否命中禁止访问的地址段 */
    private static boolean isForbidden(InetAddress addr) {
        return addr.isAnyLocalAddress()
                || addr.isLoopbackAddress()
                || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress()
                || addr.isMulticastAddress()
                || isCgnat(addr)
                || isIpv6UniqueLocal(addr)
                || isReservedIpv4(addr);
    }

    /** 100.64.0.0/10（CGNAT，运营商级 NAT） */
    private static boolean isCgnat(InetAddress addr) {
        byte[] b = addr.getAddress();
        return b.length == 4 && (b[0] & 0xff) == 100 && ((b[1] & 0xff) & 0xc0) == 64;
    }

    /** IPv6 fc00::/7（唯一本地地址） */
    private static boolean isIpv6UniqueLocal(InetAddress addr) {
        byte[] b = addr.getAddress();
        return b.length == 16 && (b[0] & 0xfe) == 0xfc;
    }

    /**
     * IPv4 保留 / 特殊用途段（{@link InetAddress} 的内置判断未覆盖的部分）：
     * 0/8（本网络）、192.0.0.0/24（IETF 协议分配）、192.0.2.0/24 与 198.51.100.0/24 与 203.0.113.0/24（TEST-NET）、
     * 198.18.0.0/15（基准测试）、240/4（保留，含 255.255.255.255）。
     */
    private static boolean isReservedIpv4(InetAddress addr) {
        byte[] b = addr.getAddress();
        if (b.length != 4) {
            return false;
        }
        int first = b[0] & 0xff;
        int second = b[1] & 0xff;
        if (first == 0 || first >= 240) {
            return true;
        }
        if (first == 192 && second == 0 && (b[2] & 0xff) == 0) {
            return true;
        }
        if (first == 192 && second == 0 && (b[2] & 0xff) == 2) {
            return true;
        }
        if (first == 198 && (second == 51 && (b[2] & 0xff) == 100 || second == 18 || second == 19)) {
            return true;
        }
        return first == 203 && second == 0 && (b[2] & 0xff) == 113;
    }

    private static URI parse(String url) {
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                throw new BizException(ErrorCode.FORBIDDEN, "仅支持 http/https 协议");
            }
            return uri;
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.FORBIDDEN, "非法 URL: " + url);
        }
    }
}
