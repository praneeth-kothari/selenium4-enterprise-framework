package com.enterprise.framework.api.auth;

/**
 * Immutable OAuth2 client-credentials for one logical test role.
 *
 * <p>{@code roleLabel} names the logical persona (e.g. {@code admin},
 * {@code readonly}) and doubles as the cache/lock key; when absent, a key is
 * derived from the client id, token URL and scope. Secrets must come from
 * environment variables via {@code TokenCredentials.fromConfig()} - never
 * hard-code them.</p>
 *
 * @param tokenUrl   OAuth2 token endpoint (POST)
 * @param clientId   OAuth2 client id
 * @param clientSecret OAuth2 client secret
 * @param scope      optional scope string (may be empty)
 * @param roleLabel  logical persona name used as the striped-lock key
 */
public record TokenCredentials(String tokenUrl, String clientId, String clientSecret,
        String scope, String roleLabel) {

    /** Builds credentials from the framework configuration:
     * {@code oauth.token.url}, {@code oauth.client.id}, {@code oauth.client.secret},
     * {@code oauth.scope}, {@code oauth.role.label}. Secrets resolve from
     * environment variables automatically through ConfigManager. */
    public static TokenCredentials fromConfig() {
        return new TokenCredentials(
                com.enterprise.framework.config.ConfigManager.get("oauth.token.url"),
                com.enterprise.framework.config.ConfigManager.get("oauth.client.id"),
                com.enterprise.framework.config.ConfigManager.get("oauth.client.secret"),
                com.enterprise.framework.config.ConfigManager.get("oauth.scope", ""),
                com.enterprise.framework.config.ConfigManager.get("oauth.role.label", "default"));
    }

    /** Stable cache/striped-lock key for this credential set. */
    public String cacheKey() {
        if (roleLabel != null && !roleLabel.isBlank()) {
            return "role:" + roleLabel.trim();
        }
        return "client:" + clientId + "@" + tokenUrl + "|" + scope;
    }
}
