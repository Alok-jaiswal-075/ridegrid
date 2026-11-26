package io.github.alokjaiswal075.ridegrid.identity.infra;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.HexFormat;
import java.util.stream.Collectors;

/**
 * Loads (or, for development, generates) the RSA key that signs access tokens.
 *
 * <p>Only the private key is read: the public key is derived from it, so the pair can't be mismatched. The key id
 * ({@code kid}) is the first 16 hex characters of the SHA-256 of the public key, so it changes exactly when the key
 * does, and resource servers can tell keys apart during a rotation.
 */
public final class SigningKeys {

    /** The PEM armor label of a PKCS#8 private key. */
    public static final String PKCS8_LABEL = "PRIVATE KEY";

    private static final String ARMOR = "-----";
    private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);
    private static final int GENERATED_KEY_BITS = 2048;

    private SigningKeys() {
    }

    public static RSAKey loadOrGenerate(Path privateKeyPem) {
        if (Files.isRegularFile(privateKeyPem) && Files.isReadable(privateKeyPem)) {
            log.info("Signing tokens with the key in {}", privateKeyPem);
            return fromPem(read(privateKeyPem));
        }
        log.warn("No signing key at {}: generated a temporary one. Tokens won't survive a restart; run `make keys`.",
                privateKeyPem.toAbsolutePath());
        return generate();
    }

    /**
     * @param pem a PKCS#8 private key, as {@code openssl genpkey} writes it (armor label {@value #PKCS8_LABEL}).
     *            An older PKCS#1 file (label {@code RSA PRIVATE KEY}) is refused with a clear message.
     */
    public static RSAKey fromPem(String pem) {
        if (!pem.strip().startsWith(ARMOR + "BEGIN " + PKCS8_LABEL + ARMOR)) {
            throw new IllegalStateException("The signing key must be an RSA private key in PKCS#8 PEM format");
        }
        String base64 = pem.lines()
                .filter(line -> !line.startsWith(ARMOR))
                .collect(Collectors.joining())
                .replaceAll("\\s", "");
        try {
            KeyFactory rsa = KeyFactory.getInstance("RSA");
            var privateKey = (RSAPrivateCrtKey) rsa.generatePrivate(
                    new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
            var publicKey = (RSAPublicKey) rsa.generatePublic(
                    new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            return toJwk(publicKey, privateKey);
        } catch (GeneralSecurityException | IllegalArgumentException | ClassCastException e) {
            throw new IllegalStateException("The signing key is not an RSA private key in PKCS#8 PEM format", e);
        }
    }

    public static RSAKey generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(GENERATED_KEY_BITS);
            var pair = generator.generateKeyPair();
            return toJwk((RSAPublicKey) pair.getPublic(), (RSAPrivateCrtKey) pair.getPrivate());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String keyId(RSAPublicKey publicKey) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(publicKey.getEncoded());
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RSAKey toJwk(RSAPublicKey publicKey, RSAPrivateCrtKey privateKey) {
        return new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyID(keyId(publicKey))
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
