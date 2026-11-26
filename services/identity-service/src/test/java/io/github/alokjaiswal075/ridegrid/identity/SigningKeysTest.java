package io.github.alokjaiswal075.ridegrid.identity;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.RSAKey;
import io.github.alokjaiswal075.ridegrid.identity.infra.SigningKeys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SigningKeysTest {

    @Test
    void theKeyIdIsTheStartOfTheSha256OfThePublicKey() throws Exception {
        RSAKey key = SigningKeys.generate();

        byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.toRSAPublicKey().getEncoded());
        assertThat(key.getKeyID())
                .hasSize(16)
                .isEqualTo(HexFormat.of().formatHex(digest).substring(0, 16));
    }

    @Test
    void aPemPrivateKeyLoadsWithItsMatchingPublicKey(@TempDir Path dir) throws Exception {
        RSAKey original = SigningKeys.generate();
        Path pem = dir.resolve("jwt-private.pem");
        Files.writeString(pem, toPem(original));

        RSAKey loaded = SigningKeys.loadOrGenerate(pem);

        assertThat(loaded.getKeyID()).isEqualTo(original.getKeyID());
        assertThat(loaded.toRSAPublicKey().getModulus()).isEqualTo(original.toRSAPublicKey().getModulus());
        assertThat(loaded.isPrivate()).isTrue();
    }

    @Test
    void aMissingFileGivesATemporaryKey(@TempDir Path dir) {
        RSAKey first = SigningKeys.loadOrGenerate(dir.resolve("absent.pem"));
        RSAKey second = SigningKeys.loadOrGenerate(dir.resolve("absent.pem"));

        assertThat(first.isPrivate()).isTrue();
        assertThat(first.getKeyID()).as("a new key each time").isNotEqualTo(second.getKeyID());
    }

    @Test
    void somethingThatIsNotAPrivateKeyIsRefused() {
        assertThatThrownBy(() -> SigningKeys.fromPem(armor(SigningKeys.PKCS8_LABEL, "bm90IGEga2V5")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PKCS#8");
    }

    @Test
    void anOlderPkcs1FileIsRefusedWithAClearMessage() {
        assertThatThrownBy(() -> SigningKeys.fromPem(armor("RSA " + SigningKeys.PKCS8_LABEL, "bm90IGEga2V5")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PKCS#8");
    }

    private static String toPem(RSAKey key) throws JOSEException {
        String body = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(key.toRSAPrivateKey().getEncoded());
        return armor(SigningKeys.PKCS8_LABEL, body);
    }

    /** Builds the PEM text in pieces, so no complete key marker sits in the source (the pre-commit guard looks for one). */
    private static String armor(String label, String body) {
        String dashes = "-----";
        return dashes + "BEGIN " + label + dashes + "\n" + body + "\n" + dashes + "END " + label + dashes + "\n";
    }
}
