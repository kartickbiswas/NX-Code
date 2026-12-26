package com.nexbytex.nxcode.ai.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Secret masking: well-known shapes, assignment values, and clean-text safety. */
public class SecretRedactorTest {

    private static String repeat(String chunk, int times) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < times; i++) {
            out.append(chunk);
        }
        return out.toString();
    }

    @Test
    public void pemBlocksAreMaskedEntirely() {
        String raw = "config below\n"
                + "-----BEGIN RSA PRIVATE KEY-----\n"
                + "MIIEpAIBAAKCAQEAyMockKeyMaterial\n"
                + "-----END RSA PRIVATE KEY-----\n"
                + "done";

        SecretRedactor.Result result = SecretRedactor.redact(raw);

        assertFalse(result.getContent().contains("MIIEpAIBAAKCAQEA"));
        assertFalse(result.getContent().contains("PRIVATE KEY-----"));
        assertTrue(result.getContent().contains(SecretRedactor.MASK));
        assertTrue(result.isRedacted());
        assertEquals(1, result.getReplacements());
    }

    @Test
    public void awsAccessKeyIsMasked() {
        SecretRedactor.Result result =
                SecretRedactor.redact("id = AKIA" + repeat("A", 16) + ";");

        assertFalse(result.getContent().contains("AKIA"));
        assertTrue(result.getContent().contains(SecretRedactor.MASK));
        assertTrue(result.getReplacements() >= 1);
    }

    @Test
    public void githubTokenIsMasked() {
        String token = "ghp_" + repeat("a1B2", 10); // 40 chars after prefix
        SecretRedactor.Result result = SecretRedactor.redact("push with " + token + " now");

        assertFalse(result.getContent().contains(token));
        assertTrue(result.getContent().contains(SecretRedactor.MASK));
    }

    @Test
    public void jwtIsMasked() {
        String jwt = "eyJhbGciOiJIUzI1NiJ9"
                + ".eyJzdWIiOiIxMjM0NTY3ODkwIn0"
                + ".SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJVadQssw5c";
        SecretRedactor.Result result = SecretRedactor.redact("header: " + jwt);

        assertFalse(result.getContent().contains("SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJVadQssw5c"));
        assertTrue(result.getContent().contains(SecretRedactor.MASK));
    }

    @Test
    public void bearerHeaderIsMasked() {
        String raw = "Authorization: Bearer " + repeat("x", 30);
        SecretRedactor.Result result = SecretRedactor.redact(raw);

        assertFalse(result.getContent().contains(repeat("x", 30)));
        assertTrue(result.getContent().startsWith("Authorization: "));
        assertTrue(result.getContent().contains(SecretRedactor.MASK));
    }

    @Test
    public void assignmentValuesAreMaskedButKeyNamesKept() {
        SecretRedactor.Result result =
                SecretRedactor.redact("password = supersecretvalue99;\ntoken: abcdef1234567890");

        assertFalse(result.getContent().contains("supersecretvalue99"));
        assertFalse(result.getContent().contains("abcdef1234567890"));
        assertTrue("key names stay readable for code context",
                result.getContent().contains("password"));
        assertTrue(result.getContent().contains("token"));
        assertEquals(2, result.getReplacements());
    }

    @Test
    public void cleanCodeIsReturnedUnchanged() {
        String code = "public class Main {\n"
                + "    public static void main(String[] args) {\n"
                + "        int tokenCount = 0;\n"
                + "        String name = \"nx-code\";\n"
                + "    }\n"
                + "}";

        SecretRedactor.Result result = SecretRedactor.redact(code);

        assertEquals(code, result.getContent());
        assertEquals(0, result.getReplacements());
        assertFalse(result.isRedacted());
    }

    @Test
    public void shortAssignmentValuesAreLeftAlone() {
        // "token = count" would be ordinary code; the 8-char floor protects it.
        String raw = "int token = count;";
        SecretRedactor.Result result = SecretRedactor.redact(raw);

        assertEquals(raw, result.getContent());
    }

    @Test
    public void emptyInputIsHandled() {
        SecretRedactor.Result result = SecretRedactor.redact("");

        assertEquals("", result.getContent());
        assertFalse(result.isRedacted());
    }

    @Test
    public void multipleSecretsAreAllCounted() {
        String raw = "a = AKIA" + repeat("B", 16) + "\n"
                + "b = ghp_" + repeat("c1D2", 10) + "\n"
                + "c = eyJhbGciOiJIUzI1NiJ9"
                + ".eyJzdWIiOiIxMjM0NTY3ODkwIn0"
                + ".SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJVadQssw5c";

        SecretRedactor.Result result = SecretRedactor.redact(raw);

        assertEquals(3, result.getReplacements());
        assertFalse(result.getContent().contains("AKIA"));
        assertFalse(result.getContent().contains("ghp_"));
        assertFalse(result.getContent().contains("SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJVadQssw5c"));
    }
}
