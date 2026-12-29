package co.com.corebank360.model.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Huella de una solicitud. Dos solicitudes con la misma clave deben tener la misma huella (RN-07). */
public record Fingerprint(String value) {
    private static final String SEPARATOR = "|";

    /** Las partes no deben contener el separador; hoy son identificadores, importes y monedas. */
    public static Fingerprint of(String... parts) {
        byte[] content = String.join(SEPARATOR, parts).getBytes(StandardCharsets.UTF_8);
        try {
            return new Fingerprint(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Toda plataforma Java incluye SHA-256", e);
        }
    }
}
