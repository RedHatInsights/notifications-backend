package com.redhat.cloud.notifications.qute.templates.extensions;

import io.quarkus.qute.TemplateExtension;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Qute helper methods used by the RBAC (User Access) email and drawer templates
 * to construct links that are passed as parameters to i18n message bundles.
 *
 * <p>These are namespace-based extensions invoked as {@code rbacLink:methodName(args)}
 * in templates, so they do not depend on a specific base object type.</p>
 *
 * <p>All user-supplied values ({@code username}, {@code name}, {@code uuid}) are
 * treated as untrusted: display text is HTML-escaped or Markdown-escaped, and URL
 * path segments are percent-encoded, consistent with {@link IntegrationsExtension}.</p>
 */
@TemplateExtension(namespace = "rbacLink")
public class RbacExtension extends BaseExtension {

    /**
     * Builds an HTML {@code <a><b>username</b></a>} link to a user's detail page.
     */
    public static String userHtml(String username, String style, String baseUrl) {
        String safeUsername = username == null ? "" : username;
        String encodedPath = URLEncoder.encode(safeUsername, StandardCharsets.UTF_8);
        String safeDisplay = escapeHtml(safeUsername);
        return "<a style=\"" + style + "\" href=\"" + baseUrl
            + "/iam/user-access/users/detail/" + encodedPath + "\"><b>" + safeDisplay + "</b></a>";
    }

    /**
     * Builds an HTML {@code <a><b>groupName</b></a>} link to a group's detail page.
     */
    public static String groupHtml(String name, Object uuid, String style, String baseUrl) {
        String safeName = name == null ? "" : name;
        String safeUuid = uuid == null ? "" : String.valueOf(uuid);
        String encodedPath = URLEncoder.encode(safeUuid, StandardCharsets.UTF_8);
        String safeDisplay = escapeHtml(safeName);
        return "<a style=\"" + style + "\" href=\"" + baseUrl
            + "/iam/user-access/groups/detail/" + encodedPath + "\"><b>" + safeDisplay + "</b></a>";
    }

    /**
     * Builds a Markdown bold link to a user's detail page for drawer notifications.
     */
    public static String userMd(String username, String baseUrl, String queryParams) {
        String safeUsername = username == null ? "" : username;
        String encodedPath = URLEncoder.encode(safeUsername, StandardCharsets.UTF_8);
        String safeDisplay = escapeMd(safeUsername);
        return "**[" + safeDisplay + "](" + baseUrl
            + "/iam/user-access/users/detail/" + encodedPath + "?" + queryParams + ")**";
    }

    /**
     * Builds a Markdown bold link to a group's detail page for drawer notifications.
     */
    public static String groupMd(String name, Object uuid, String baseUrl, String queryParams) {
        String safeName = name == null ? "" : name;
        String safeUuid = uuid == null ? "" : String.valueOf(uuid);
        String encodedPath = URLEncoder.encode(safeUuid, StandardCharsets.UTF_8);
        String safeDisplay = escapeMd(safeName);
        return "**[" + safeDisplay + "](" + baseUrl
            + "/iam/user-access/groups/detail/" + encodedPath + "?" + queryParams + ")**";
    }

    /**
     * Builds an HTML {@code <a><b>roleName</b></a>} link to a role's detail page.
     */
    public static String roleHtml(String name, Object uuid, String style, String baseUrl) {
        String safeName = name == null ? "" : name;
        String safeUuid = uuid == null ? "" : String.valueOf(uuid);
        String encodedPath = URLEncoder.encode(safeUuid, StandardCharsets.UTF_8);
        String safeDisplay = escapeHtml(safeName);
        return "<a style=\"" + style + "\" href=\"" + baseUrl
            + "/iam/user-access/roles/detail/" + encodedPath + "\"><b>" + safeDisplay + "</b></a>";
    }

    /**
     * Builds a Markdown bold link to a role's detail page for drawer notifications.
     */
    public static String roleMd(String name, Object uuid, String baseUrl, String queryParams) {
        String safeName = name == null ? "" : name;
        String safeUuid = uuid == null ? "" : String.valueOf(uuid);
        String encodedPath = URLEncoder.encode(safeUuid, StandardCharsets.UTF_8);
        String safeDisplay = escapeMd(safeName);
        return "**[" + safeDisplay + "](" + baseUrl
            + "/iam/user-access/roles/detail/" + encodedPath + "?" + queryParams + ")**";
    }

    /**
     * Returns HTML bold text (no link). Used for deleted items where the link target no longer exists.
     */
    public static String boldHtml(String text) {
        String safeText = text == null ? "" : text;
        return "<b>" + escapeHtml(safeText) + "</b>";
    }

    /**
     * Returns Markdown bold text (no link). Used for deleted items where the link target no longer exists.
     */
    public static String boldMd(String text) {
        String safeText = text == null ? "" : text;
        return "**" + escapeMd(safeText) + "**";
    }

    /**
     * Builds an HTML {@code <a><b>text</b></a>} link to any URL.
     * Used for generic links such as access-request URLs or email addresses.
     */
    public static String linkHtml(String text, String url, String style) {
        String safeText = text == null ? "" : text;
        String safeUrl = url == null ? "" : url;
        return "<a style=\"" + style + "\" href=\"" + sanitizeUrlForHtml(safeUrl) + "\"><b>" + escapeHtml(safeText) + "</b></a>";
    }

    /**
     * Builds a Markdown bold link to any URL for drawer notifications.
     */
    public static String linkMd(String text, String url, String queryParams) {
        String safeText = text == null ? "" : text;
        String safeUrl = url == null ? "" : url;
        return "**[" + escapeMd(safeText) + "](" + sanitizeUrlForMd(safeUrl) + "?" + queryParams + ")**";
    }

    /**
     * Builds a plain (non-bold) Markdown link. Used where the link is inline in a sentence
     * and bold styling is not appropriate.
     */
    public static String plainLinkMd(String text, String url, String queryParams) {
        String safeText = text == null ? "" : text;
        String safeUrl = url == null ? "" : url;
        return "[" + escapeMd(safeText) + "](" + sanitizeUrlForMd(safeUrl) + "?" + queryParams + ")";
    }

    /**
     * Builds a plain (non-bold) HTML link. Used where the link is inline in a sentence
     * and bold styling is not appropriate.
     */
    public static String plainLinkHtml(String text, String url, String style) {
        String safeText = text == null ? "" : text;
        String safeUrl = url == null ? "" : url;
        return "<a style=\"" + style + "\" href=\"" + sanitizeUrlForHtml(safeUrl) + "\">" + escapeHtml(safeText) + "</a>";
    }

    /**
     * Builds an HTML {@code <a>text</a>} mailto link.
     */
    public static String mailtoHtml(String email, String style) {
        String safeEmail = email == null ? "" : email;
        return "<a style=\"" + style + "\" href=\"mailto:" + escapeHtml(safeEmail) + "\"><b>" + escapeHtml(safeEmail) + "</b></a>";
    }

    /**
     * Builds a plain Markdown link to the IAM access-requests page.
     * Used by the TAM access request drawer template.
     */
    public static String accessRequestsLinkMd(String label, String baseUrl, String queryParams) {
        String safeLabel = label == null ? "" : label;
        String safeUrl = baseUrl == null ? "" : baseUrl;
        return "[" + escapeMd(safeLabel) + "](" + safeUrl + "/iam/user-access/access-requests?" + queryParams + ")";
    }

    /**
     * Builds an HTML link to the IAM access-requests page.
     * Used by the TAM access request email template.
     */
    public static String accessRequestsLinkHtml(String label, String style, String baseUrl) {
        String safeLabel = label == null ? "" : label;
        String safeUrl = baseUrl == null ? "" : baseUrl;
        return "<a style=\"" + style + "\" href=\"" + safeUrl
            + "/iam/user-access/access-requests\"><b>" + escapeHtml(safeLabel) + "</b></a>";
    }

    /**
     * Builds an HTML link to the IAM user-access groups page.
     * Used by the request-access email template.
     */
    public static String userAccessGroupsLinkHtml(String label, String style, String baseUrl) {
        String safeLabel = label == null ? "" : label;
        String safeUrl = baseUrl == null ? "" : baseUrl;
        return "<a target=\"blank\" style=\"" + style + "\" href=\"" + safeUrl
            + "/iam/user-access/groups\"><b>" + escapeHtml(safeLabel) + "</b></a>";
    }

    /**
     * Sanitizes a URL for safe insertion into an HTML {@code href="..."} attribute.
     * Escapes HTML special characters to prevent attribute breakout, and validates
     * that the URL scheme is an allowed protocol to block {@code javascript:} URIs.
     */
    private static String sanitizeUrlForHtml(String url) {
        if (!isAllowedScheme(url)) {
            return "#";
        }
        return escapeHtml(url);
    }

    /**
     * Sanitizes a URL for safe insertion into a Markdown link target {@code ](url)}.
     * Percent-encodes characters that would break the Markdown link syntax.
     */
    private static String sanitizeUrlForMd(String url) {
        if (!isAllowedScheme(url)) {
            return "#";
        }
        return url.replace("(", "%28")
            .replace(")", "%29")
            .replace(" ", "%20");
    }

    /**
     * Returns true if the URL uses an allowed scheme (http, https, mailto)
     * or is a relative path starting with {@code /}.
     */
    private static boolean isAllowedScheme(String url) {
        if (url == null || url.isEmpty()) {
            return true;
        }
        String lower = url.strip().toLowerCase();
        return lower.startsWith("http://")
            || lower.startsWith("https://")
            || lower.startsWith("mailto:")
            || lower.startsWith("/");
    }

    /**
     * Escapes Markdown link-breaking characters in display text to prevent
     * link injection via attacker-controlled usernames or group names.
     */
    private static String escapeMd(String value) {
        return value.replace("\\", "\\\\")
            .replace("[", "\\[")
            .replace("]", "\\]")
            .replace("(", "\\(")
            .replace(")", "\\)")
            .replace("`", "\\`")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\n", " ")
            .replace("\r", " ");
    }
}
