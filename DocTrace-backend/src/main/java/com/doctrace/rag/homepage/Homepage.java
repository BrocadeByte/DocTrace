package com.doctrace.rag.homepage;

import com.doctrace.rag.common.exception.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public record Homepage(
        @NotNull Mode mode,
        @Valid @NotNull Site site,
        @NotNull @Size(max = 32) List<@Valid @NotNull Section> sections,
        @NotNull @Size(max = 500000) String html,
        @NotNull @Size(max = 150000) String css,
        @NotNull @Size(max = 2048) String url,
        boolean showLogin
) {
    public enum Mode { DEFAULT, VISUAL, HTML, EXTERNAL }

    public record Site(
            @NotNull @Size(max = 64) String name,
            @NotNull @Size(max = 128) String title,
            @NotNull @Size(max = 512) String description,
            @NotNull @Size(max = 360000) String logo,
            @NotNull @Size(max = 360000) String favicon,
            @NotNull @Pattern(regexp = "#[0-9a-fA-F]{6}") String primary,
            @NotNull @Size(max = 720000) String background,
            @NotNull @Size(max = 256) String copyright,
            @NotNull @Size(max = 128) String filing,
            @NotNull @Size(max = 2048) String filingUrl
    ) {}

    public record Section(
            @NotNull @Pattern(regexp = "[a-z][a-z0-9-]{0,63}") String id,
            @NotNull @Pattern(regexp = "nav|hero|features|workflow|cases|cta|footer|notice|text") String type,
            boolean enabled,
            @NotNull @Size(max = 80) String tag,
            @NotNull @Size(max = 256) String title,
            @NotNull @Size(max = 256) String accent,
            @NotNull @Size(max = 5000) String description,
            @NotNull @Size(max = 80) String primary,
            @NotNull @Size(max = 80) String secondary,
            @NotNull @Size(max = 32) List<@Valid @NotNull Item> items
    ) {}

    public record Item(
            @NotNull @Size(max = 128) String title,
            @NotNull @Size(max = 1024) String desc,
            @NotNull @Size(max = 2048) String href,
            @NotNull @Size(max = 64) String group,
            boolean bottom,
            boolean newTab
    ) {}

    private static boolean webUrl(String value) {
        try {
            var uri = URI.create(value);
            return uri.getHost() != null && uri.getUserInfo() == null
                    && ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static void checkLink(String value) {
        if (value.isEmpty() || value.startsWith("#") || webUrl(value)) return;
        if (value.startsWith("/") && !value.startsWith("//") && !value.contains("\\")
                && value.chars().noneMatch(Character::isISOControl)) return;
        throw new BusinessException("链接仅支持 http(s) 网址、站内路径或页面锚点");
    }

    private static void checkImage(String value) {
        if (value.isEmpty() || value.matches("data:image/(png|jpeg|webp|gif);base64,[A-Za-z0-9+/]+=*")) return;
        if (value.length() <= 2048 && webUrl(value)) return;
        throw new BusinessException("请使用有效的图片网址，或上传 PNG、JPEG、WebP、GIF 图片");
    }

    void check(boolean publishing) {
        checkImage(site.logo);
        checkImage(site.favicon);
        if (!site.background.matches("#[a-fA-F0-9]{6}")) checkImage(site.background);
        checkLink(site.filingUrl);
        Set<String> ids = new HashSet<>();
        for (var section : sections) {
            if (!ids.add(section.id)) throw new BusinessException("模块标识重复");
            if (section.type.equals("text")) checkImage(section.accent);
            for (var item : section.items) {
                checkLink(item.href);
                if (publishing && mode == Mode.VISUAL && section.enabled && section.type.equals("footer")
                        && item.bottom && (item.title.isBlank() || item.href.isBlank()))
                    throw new BusinessException("请补全页脚底部链接的文字和网址");
            }
        }
        if (!publishing) return;
        if (mode != Mode.DEFAULT && site.name.isBlank()) throw new BusinessException("请填写网站名称");
        if (mode == Mode.HTML && html.isBlank()) throw new BusinessException("请填写首页 HTML");
        if (mode == Mode.EXTERNAL && !webUrl(url)) throw new BusinessException("请填写完整的外部网页地址");
        if (mode == Mode.VISUAL && sections.stream().noneMatch(s -> s.enabled && !s.type.equals("nav") && !s.type.equals("footer")))
            throw new BusinessException("请至少显示一个正文模块");
    }

    // 未启用的模式和隐藏模块可以留在编辑器中，但不能通过公开接口下载。
    Homepage forVisitor() {
        if (mode == Mode.DEFAULT) return null;
        var visible = mode == Mode.VISUAL ? sections.stream().filter(Section::enabled).toList() : List.<Section>of();
        boolean footer = visible.stream().anyMatch(s -> s.type.equals("footer"));
        boolean brand = footer || mode == Mode.HTML || visible.stream().anyMatch(s -> s.type.equals("nav"));
        boolean hero = visible.stream().anyMatch(s -> s.type.equals("hero"));
        Site branding = new Site(site.name, site.title, site.description, brand ? site.logo : "",
                site.favicon, site.primary, hero ? site.background : "",
                footer || mode == Mode.HTML ? site.copyright : "", footer ? site.filing : "", footer ? site.filingUrl : "");
        return new Homepage(mode, branding, visible, mode == Mode.HTML ? html : "",
                mode == Mode.HTML ? css : "", mode == Mode.EXTERNAL ? url : "", showLogin);
    }
}
