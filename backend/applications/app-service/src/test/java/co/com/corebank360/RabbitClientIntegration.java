package co.com.corebank360;

import reactor.blockhound.BlockHound;
import reactor.blockhound.integration.BlockHoundIntegration;

/**
 * El cliente de RabbitMQ usa candados muy breves al leer una respuesta. Ocurre en su propio hilo, que no atiende
 * solicitudes, así que se permite solo ahí. Ver docs/decisiones.md.
 */
public class RabbitClientIntegration implements BlockHoundIntegration {

    @Override
    public void applyTo(BlockHound.Builder builder) {
        builder.allowBlockingCallsInside("com.rabbitmq.client.impl.AMQConnection", "handleReadFrame");
    }
}
