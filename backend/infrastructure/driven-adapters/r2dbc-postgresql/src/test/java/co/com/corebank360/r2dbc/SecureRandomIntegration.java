package co.com.corebank360.r2dbc;

import reactor.blockhound.BlockHound;
import reactor.blockhound.integration.BlockHoundIntegration;

/**
 * En Linux, SecureRandom lee /dev/urandom y BlockHound lo marca por ser un archivo. Esa lectura nunca espera
 * datos, así que se permite solo dentro del generador. Ver docs/decisiones.md.
 */
public class SecureRandomIntegration implements BlockHoundIntegration {

    @Override
    public void applyTo(BlockHound.Builder builder) {
        builder.allowBlockingCallsInside("sun.security.provider.NativePRNG$RandomIO", "readFully")
                .allowBlockingCallsInside("sun.security.provider.NativePRNG$RandomIO", "ensureBufferValid");
    }
}
