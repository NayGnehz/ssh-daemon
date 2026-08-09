package com.sshdaemon.sshd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

class AuthenticationPolicyTest {

    private static Stream<Arguments> authenticationCombinations() {
        return Stream.of(
                Arguments.of(false, false, false, false, true),
                Arguments.of(false, false, true, false, true),
                Arguments.of(false, true, false, false, true),
                Arguments.of(false, true, true, false, true),
                Arguments.of(true, false, false, false, true),
                Arguments.of(true, false, true, false, true),
                Arguments.of(true, true, false, true, false),
                Arguments.of(true, true, true, true, true)
        );
    }

    @ParameterizedTest(name = "key requested={0}, keys loaded={1}, password requested={2}")
    @MethodSource("authenticationCombinations")
    @DisplayName("Should resolve every authentication setting combination")
    void resolvesAuthenticationTruthTable(boolean publicKeyRequested,
                                          boolean authorizedKeysLoaded,
                                          boolean passwordRequested,
                                          boolean expectedPublicKeyEnabled,
                                          boolean expectedPasswordEnabled) {
        AuthenticationPolicy policy = AuthenticationPolicy.resolve(
                publicKeyRequested,
                authorizedKeysLoaded,
                passwordRequested
        );

        assertEquals(expectedPublicKeyEnabled, policy.isPublicKeyAuthenticationEnabled());
        assertEquals(expectedPasswordEnabled, policy.isPasswordAuthenticationEnabled());
    }

    @ParameterizedTest
    @ValueSource(strings = {"password", "123456", " "})
    @DisplayName("Should accept every non-empty password")
    void acceptsNonEmptyPasswords(String password) {
        AuthenticationPolicy policy = AuthenticationPolicy.resolve(false, false, false);

        assertTrue(policy.isPasswordUsable(password));
        assertTrue(policy.isConfigurationUsable(password));
    }

    @Test
    @DisplayName("Should reject an empty password when password authentication is effective")
    void rejectsEmptyPasswordWhenPasswordAuthenticationIsEffective() {
        AuthenticationPolicy policy = AuthenticationPolicy.resolve(false, false, false);

        assertFalse(policy.isPasswordUsable(""));
        assertFalse(policy.isConfigurationUsable(""));
    }

    @Test
    @DisplayName("Should reject a null password when password authentication is effective")
    void rejectsNullPasswordWhenPasswordAuthenticationIsEffective() {
        AuthenticationPolicy policy = AuthenticationPolicy.resolve(false, false, false);

        assertFalse(policy.isPasswordUsable(null));
        assertFalse(policy.isConfigurationUsable(null));
    }

    @Test
    @DisplayName("Should allow an empty password when only public key authentication is effective")
    void allowsEmptyPasswordForPublicKeyOnlyAuthentication() {
        AuthenticationPolicy policy = AuthenticationPolicy.resolve(true, true, false);

        assertFalse(policy.isPasswordUsable(""));
        assertTrue(policy.isConfigurationUsable(""));
    }
}
