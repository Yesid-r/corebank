package co.com.corebank360.model.idempotency;

import co.com.corebank360.model.shared.BusinessException;
import co.com.corebank360.model.shared.ErrorCode;

public record IdempotencyKey(String value) {
    public IdempotencyKey {
        // ASCII visible: evita caracteres de control en logs y claves que parecen iguales sin serlo.
        if (value == null || !value.matches("[\\x21-\\x7E]{8,128}")) {
            throw new BusinessException(ErrorCode.INVALID_TRANSFER,
                    "La clave de idempotencia debe tener entre 8 y 128 caracteres ASCII visibles");
        }
    }
}
