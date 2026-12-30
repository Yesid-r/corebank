package ejemplos;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Lo que necesitan los ejemplos y no hay que mirar: PostgreSQL y atajos de JDBC. */
final class Bd {
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    static {
        POSTGRES.start();
    }

    private Bd() {
    }

    static Connection conectar() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    /** Conexión con una transacción abierta. Si se cierra sin confirmar, nada de lo hecho queda. */
    static Connection transaccion() throws SQLException {
        Connection conexion = conectar();
        conexion.setAutoCommit(false);
        return conexion;
    }

    static void preparar(String sql) throws SQLException {
        try (Connection conexion = conectar(); Statement sentencia = conexion.createStatement()) {
            sentencia.execute(sql);
        }
    }

    /** Devuelve cuántas filas cambió. */
    static int ejecutar(Connection conexion, String sql, Object... valores) throws SQLException {
        try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            asignar(sentencia, valores);
            return sentencia.executeUpdate();
        }
    }

    static long numero(Connection conexion, String sql, Object... valores) throws SQLException {
        try (PreparedStatement sentencia = conexion.prepareStatement(sql)) {
            asignar(sentencia, valores);
            var filas = sentencia.executeQuery();
            filas.next();
            return filas.getLong(1);
        }
    }

    static long numero(String sql, Object... valores) throws SQLException {
        try (Connection conexion = conectar()) {
            return numero(conexion, sql, valores);
        }
    }

    /** Ejecuta en otro hilo, como otra persona al mismo tiempo. */
    static <T> FutureTask<T> aLaVez(Callable<T> tarea) {
        var futuro = new FutureTask<>(tarea);
        Thread.startVirtualThread(futuro);
        return futuro;
    }

    /** El error con el que terminó, o {@code null} si terminó bien. */
    static SQLException errorDe(FutureTask<?> futuro) throws InterruptedException {
        try {
            futuro.get();
            return null;
        } catch (ExecutionException e) {
            return (SQLException) e.getCause();
        }
    }

    private static void asignar(PreparedStatement sentencia, Object... valores) throws SQLException {
        for (int i = 0; i < valores.length; i++) {
            sentencia.setObject(i + 1, valores[i]);
        }
    }
}
