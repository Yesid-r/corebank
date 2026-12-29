package co.com.corebank360.r2dbc.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "adapters.r2dbc")
public record PostgresqlConnectionProperties(String host, int port, String database, String schema, String username,
                                             String password, int poolSize, Duration acquireTimeout,
                                             Duration lockTimeout) {
    /** Sin la contraseña: este valor puede terminar en un log. */
    @Override
    public String toString() {
        return "PostgresqlConnectionProperties[" + username + "@" + host + ":" + port + "/" + database + "]";
    }
}
