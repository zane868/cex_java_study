package com.zood.cex.auth.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public final class SupabaseJwtVerifier {
    private final String issuer;
    private final String audience;
    private final URI jwksUri;
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, PublicKey> keys = new ConcurrentHashMap<>();

    public SupabaseJwtVerifier(
            @Value("${app.supabase.jwt-issuer}") String issuer,
            @Value("${app.supabase.jwks-url}") String jwksUrl,
            @Value("${app.supabase.jwt-audience:authenticated}") String audience
    ) {
        this.issuer = issuer;
        this.jwksUri = URI.create(jwksUrl);
        this.audience = audience;
    }

    public SupabaseUserPrincipal verify(String token) {
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            throw new IllegalArgumentException("invalid JWT format");
        }

        JsonNode header = readJson(decode(parts[0]), "invalid JWT header");
        JsonNode claims = readJson(decode(parts[1]), "invalid JWT claims");
        String kid = text(header, "kid");
        String algorithm = text(header, "alg");
        if (!"RS256".equals(algorithm) && !"ES256".equals(algorithm)) {
            throw new IllegalArgumentException("unsupported JWT algorithm: " + algorithm);
        }
        if (!issuer.equals(text(claims, "iss"))) {
            throw new IllegalArgumentException("invalid JWT issuer");
        }
        if (!hasAudience(claims.path("aud"), audience)) {
            throw new IllegalArgumentException("invalid JWT audience");
        }
        long expiresAt = claims.path("exp").asLong(0L);
        if (Instant.now().getEpochSecond() >= expiresAt) {
            throw new IllegalArgumentException("JWT is expired");
        }

        PublicKey publicKey = key(kid);
        verifySignature(publicKey, algorithm, parts[0] + "." + parts[1], parts[2]);
        String subject = text(claims, "sub");
        UUID.fromString(subject);
        String role = textOrDefault(claims, "role", "");
        if (!"authenticated".equals(role)) {
            throw new IllegalArgumentException("invalid JWT role");
        }
        return new SupabaseUserPrincipal(
                subject,
                textOrNull(claims, "email"),
                role
        );
    }

    private static boolean hasAudience(JsonNode audienceNode, String expectedAudience) {
        if (audienceNode.isTextual()) {
            return expectedAudience.equals(audienceNode.asText());
        }
        if (audienceNode.isArray()) {
            for (JsonNode value : audienceNode) {
                if (value.isTextual() && expectedAudience.equals(value.asText())) {
                    return true;
                }
            }
        }
        return false;
    }

    private PublicKey key(String kid) {
        if (kid == null || kid.isBlank()) {
            throw new IllegalArgumentException("JWT kid is missing");
        }
        return keys.computeIfAbsent(kid, this::fetchKey);
    }

    private PublicKey fetchKey(String kid) {
        try {
            HttpRequest request = HttpRequest.newBuilder(jwksUri).GET().build();
            String body = httpClient.send(request, HttpResponse.BodyHandlers.ofString()).body();
            JsonNode keysNode = objectMapper.readTree(body).path("keys");
            if (!keysNode.isArray()) {
                throw new IllegalArgumentException("invalid JWKS response");
            }
            for (JsonNode keyNode : keysNode) {
                if (kid.equals(text(keyNode, "kid"))) {
                    return publicKeyFromJwk(keyNode);
                }
            }
            throw new IllegalArgumentException("JWKS key not found");
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("failed to fetch Supabase JWKS key", exception);
        }
    }

    private PublicKey publicKeyFromJwk(JsonNode keyNode) throws Exception {
        String keyType = text(keyNode, "kty");
        if ("RSA".equals(keyType)) {
            BigInteger modulus = new BigInteger(1, Base64.getUrlDecoder().decode(text(keyNode, "n")));
            BigInteger exponent = new BigInteger(1, Base64.getUrlDecoder().decode(text(keyNode, "e")));
            return KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(modulus, exponent));
        }
        if ("EC".equals(keyType)) {
            AlgorithmParameters parameters = AlgorithmParameters.getInstance("EC");
            parameters.init(new ECGenParameterSpec(curveName(text(keyNode, "crv"))));
            ECParameterSpec ecSpec = parameters.getParameterSpec(ECParameterSpec.class);
            BigInteger x = new BigInteger(1, Base64.getUrlDecoder().decode(text(keyNode, "x")));
            BigInteger y = new BigInteger(1, Base64.getUrlDecoder().decode(text(keyNode, "y")));
            return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), ecSpec));
        }
        throw new IllegalArgumentException("unsupported JWKS key type: " + keyType);
    }

    private static String curveName(String crv) {
        return switch (crv) {
            case "P-256" -> "secp256r1";
            case "P-384" -> "secp384r1";
            case "P-521" -> "secp521r1";
            default -> throw new IllegalArgumentException("unsupported EC curve: " + crv);
        };
    }

    private static void verifySignature(PublicKey publicKey, String algorithm, String signingInput, String encodedSignature) {
        String signatureAlgorithm = switch (algorithm) {
            case "RS256" -> "SHA256withRSA";
            case "ES256" -> "SHA256withECDSA";
            default -> throw new IllegalArgumentException("unsupported JWT algorithm: " + algorithm);
        };
        try {
            Signature signature = Signature.getInstance(signatureAlgorithm);
            signature.initVerify(publicKey);
            signature.update(signingInput.getBytes(StandardCharsets.UTF_8));
            byte[] signatureBytes = Base64.getUrlDecoder().decode(encodedSignature);
            if ("ES256".equals(algorithm)) {
                signatureBytes = jwsEcSignatureToDer(signatureBytes);
            }
            if (!signature.verify(signatureBytes)) {
                throw new IllegalArgumentException("invalid JWT signature");
            }
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalArgumentException("failed to verify JWT signature", exception);
        }
    }

    private static byte[] jwsEcSignatureToDer(byte[] jwsSignature) {
        int componentLength = jwsSignature.length / 2;
        byte[] rBytes = Arrays.copyOfRange(jwsSignature, 0, componentLength);
        byte[] sBytes = Arrays.copyOfRange(jwsSignature, componentLength, jwsSignature.length);
        byte[] derR = derEncodeInteger(rBytes);
        byte[] derS = derEncodeInteger(sBytes);
        int contentLength = derR.length + derS.length;
        byte[] der = new byte[2 + contentLength + lengthBytes(contentLength)];
        int offset = 0;
        der[offset++] = 0x30;
        offset = writeDerLength(der, offset, contentLength);
        System.arraycopy(derR, 0, der, offset, derR.length);
        offset += derR.length;
        System.arraycopy(derS, 0, der, offset, derS.length);
        return der;
    }

    private static byte[] derEncodeInteger(byte[] value) {
        int start = 0;
        while (start < value.length - 1 && value[start] == 0) {
            start++;
        }
        byte[] trimmed = Arrays.copyOfRange(value, start, value.length);
        if ((trimmed[0] & 0x80) != 0) {
            trimmed = concat(new byte[]{0}, trimmed);
        }
        byte[] encoded = new byte[2 + trimmed.length + lengthBytes(trimmed.length)];
        int offset = 0;
        encoded[offset++] = 0x02;
        offset = writeDerLength(encoded, offset, trimmed.length);
        System.arraycopy(trimmed, 0, encoded, offset, trimmed.length);
        return encoded;
    }

    private static int lengthBytes(int length) {
        return length > 127 ? 2 : (length > 0 ? 0 : 0);
    }

    private static int writeDerLength(byte[] target, int offset, int length) {
        if (length < 128) {
            target[offset++] = (byte) length;
            return offset;
        }
        target[offset++] = (byte) 0x81;
        target[offset++] = (byte) length;
        return offset;
    }

    private static byte[] concat(byte[] prefix, byte[] suffix) {
        byte[] combined = new byte[prefix.length + suffix.length];
        System.arraycopy(prefix, 0, combined, 0, prefix.length);
        System.arraycopy(suffix, 0, combined, prefix.length, suffix.length);
        return combined;
    }

    private JsonNode readJson(String json, String errorMessage) {
        try {
            return objectMapper.readTree(json);
        } catch (Exception exception) {
            throw new IllegalArgumentException(errorMessage, exception);
        }
    }

    private static String decode(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            throw new IllegalArgumentException("missing JWT field " + field);
        }
        return value.asText();
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static String textOrDefault(JsonNode node, String field, String defaultValue) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? defaultValue : value.asText();
    }
}
