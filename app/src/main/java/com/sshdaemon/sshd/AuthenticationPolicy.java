package com.sshdaemon.sshd;

/**
 * Resolves the effective SSH authentication methods from the requested settings and the
 * authorized-keys load result.
 */
public final class AuthenticationPolicy {

    private final boolean publicKeyAuthenticationEnabled;
    private final boolean passwordAuthenticationEnabled;

    private AuthenticationPolicy(boolean publicKeyAuthenticationEnabled,
                                 boolean passwordAuthenticationEnabled) {
        this.publicKeyAuthenticationEnabled = publicKeyAuthenticationEnabled;
        this.passwordAuthenticationEnabled = passwordAuthenticationEnabled;
    }

    public static AuthenticationPolicy resolve(boolean publicKeyAuthenticationRequested,
                                               boolean authorizedKeysLoaded,
                                               boolean passwordAuthenticationRequested) {
        boolean usablePublicKeyAuthentication =
                publicKeyAuthenticationRequested && authorizedKeysLoaded;
        boolean effectivePasswordAuthentication =
                passwordAuthenticationRequested || !usablePublicKeyAuthentication;
        return new AuthenticationPolicy(
                usablePublicKeyAuthentication,
                effectivePasswordAuthentication
        );
    }

    public boolean isPublicKeyAuthenticationEnabled() {
        return publicKeyAuthenticationEnabled;
    }

    public boolean isPasswordAuthenticationEnabled() {
        return passwordAuthenticationEnabled;
    }

    public boolean isPasswordUsable(String password) {
        return password != null && !password.isEmpty();
    }

    public boolean isConfigurationUsable(String password) {
        return !passwordAuthenticationEnabled || isPasswordUsable(password);
    }
}
