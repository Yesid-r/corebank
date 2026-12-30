package co.com.corebank360.usecase.event;

import java.util.Optional;

public record PublishedBatch(int published, int failed, Optional<Throwable> firstError) {
    /** Un lote lleno sugiere que quedan más: conviene seguir sin esperar. */
    public boolean isFull() {
        return published == PublishOutboxUseCase.BATCH_SIZE;
    }
}
