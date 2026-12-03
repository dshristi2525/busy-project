package com.ticketing.dev;

import com.ticketing.TicketingApplication;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.io.File;
import org.springframework.boot.SpringApplication;

/**
 * Runs the app locally against an embedded Postgres, with no database to install.
 *
 * <pre>  ./mvnw spring-boot:test-run</pre>
 *
 * Data is kept in backend/target/dev-pg between runs (delete it to re-seed). This class lives in
 * test sources, so the embedded database never ships in the production jar.
 */
public final class LocalDevApplication {

    private LocalDevApplication() {}

    public static void main(String[] args) throws Exception {
        File dataDir = new File("target/dev-pg");
        EmbeddedPostgres pg = EmbeddedPostgres.builder()
                .setPort(54329)
                .setDataDirectory(dataDir)
                .setCleanDataDirectory(false)
                .start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                pg.close();
            } catch (Exception ignored) {
                // shutting down anyway
            }
        }));

        System.setProperty("spring.datasource.url", pg.getJdbcUrl("postgres", "postgres"));
        System.setProperty("spring.datasource.username", "postgres");
        System.setProperty("spring.datasource.password", "");
        SpringApplication.run(TicketingApplication.class, args);
    }
}
