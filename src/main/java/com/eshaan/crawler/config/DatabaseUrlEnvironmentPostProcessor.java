package com.eshaan.crawler.config;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Lets the app run on hosting platforms (Render, Railway, Heroku) without any configuration glue.
 *
 * <p>Those platforms hand you the database as ONE environment variable in URL form:
 * <pre>DATABASE_URL=postgres://user:password@host:5432/dbname</pre>
 * but JDBC wants {@code jdbc:postgresql://host:5432/dbname} with the user and password given
 * separately. This class converts the first into the second, so a deployment only has to wire up
 * {@code DATABASE_URL}.
 *
 * <p>An explicitly set {@code JDBC_DATABASE_URL} always wins, and nothing happens when
 * {@code DATABASE_URL} is absent (local development uses the Docker database from the defaults).
 * It runs early, before the datasource is created, which is why it is an
 * {@link EnvironmentPostProcessor} rather than an ordinary bean.
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String raw = environment.getProperty("DATABASE_URL");
        if (raw == null || raw.isBlank() || environment.containsProperty("JDBC_DATABASE_URL")) {
            return;
        }
        Map<String, Object> settings = toSpringDatasourceSettings(raw.trim());
        if (settings == null) {
            // The value is deliberately not printed: it contains the password.
            System.err.println("[crawler] DATABASE_URL is set but is not a valid postgres:// URL; ignoring it");
            return;
        }
        environment.getPropertySources().addFirst(new MapPropertySource("databaseUrl", settings));
    }

    /**
     * @return {@code spring.datasource.*} settings, or null if {@code raw} is not a PostgreSQL URL
     */
    static Map<String, Object> toSpringDatasourceSettings(String raw) {
        URI uri;
        try {
            uri = URI.create(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equals("postgres") || scheme.equals("postgresql")) || uri.getHost() == null) {
            return null;
        }

        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(uri.getHost());
        if (uri.getPort() != -1) {
            jdbc.append(':').append(uri.getPort());
        }
        jdbc.append(uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath());
        if (uri.getRawQuery() != null) {
            jdbc.append('?').append(uri.getRawQuery());
        }

        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("spring.datasource.url", jdbc.toString());
        String userInfo = uri.getUserInfo();                 // already percent-decoded
        if (userInfo != null && !userInfo.isEmpty()) {
            int colon = userInfo.indexOf(':');
            settings.put("spring.datasource.username", colon < 0 ? userInfo : userInfo.substring(0, colon));
            if (colon >= 0) {
                settings.put("spring.datasource.password", userInfo.substring(colon + 1));
            }
        }
        return settings;
    }
}
