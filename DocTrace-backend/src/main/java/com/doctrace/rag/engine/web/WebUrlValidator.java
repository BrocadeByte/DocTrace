package com.doctrace.rag.engine.web;

import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;

/** 仅接收标准端口的公开网页。目标网址只作为 Extract 参数，本机不直接请求网页。 */
public final class WebUrlValidator {
    private WebUrlValidator() {}

    public static String normalize(String value) {
        if (value == null || value.length() > 2048) return null;
        try {
            URI u = URI.create(value.strip()).normalize();
            if (u.getScheme() == null || u.getHost() == null) return null;
            String scheme = u.getScheme().toLowerCase(Locale.ROOT);
            String host = u.getHost().toLowerCase(Locale.ROOT);
            if (!(scheme.equals("https") || scheme.equals("http")) || u.getRawUserInfo() != null
                    || (u.getPort() != -1 && u.getPort() != (scheme.equals("https") ? 443 : 80))
                    || !host.matches("[a-z0-9.-]+\\.[a-z]{2,63}") || host.endsWith(".local")
                    || host.endsWith(".internal") || host.endsWith(".localhost") || host.endsWith(".home.arpa")
                    || host.endsWith(".lan") || host.startsWith("metadata.")) return null;
            if (u.getQuery() != null && u.getQuery().toLowerCase(Locale.ROOT)
                    .matches(".*(?:^|&)(?:access_token|token|api[_-]?key|password|signature|x-amz-signature)=.*")) return null;
            String path = u.getRawPath().isEmpty() ? "/" : u.getRawPath();
            return scheme + "://" + host + path + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    public static boolean isPublic(String value) {
        String normalized = normalize(value);
        if (normalized == null) return false;
        try {
            for (InetAddress address : InetAddress.getAllByName(URI.create(normalized).getHost())) {
                if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
                byte[] bytes = address.getAddress();
                int first = bytes[0] & 255, second = bytes[1] & 255;
                if (bytes.length == 16 && ((first & 224) != 32 || (first == 32 && second == 2))) return false;
                if (bytes.length == 4 && (first == 0 || first >= 224 || first == 100 && second >= 64 && second <= 127)) return false;
                // 部分代理把公网域名解析为 198.18/15 的虚拟地址。此处仅把域名提交给远程 Extract，
                // 不会连接本机解析出的地址。字面 IP、回环和私有网段仍不可使用。
            }
            return true;
        } catch (java.net.UnknownHostException ex) {
            return false;
        }
    }
}
