package com.scare.backend.global.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatabaseProfileTests {
    @Test
    void cloudProfileBindsConnectorWithoutConnectingAndKeepsMigrationsAndRealMail() {
        config("spring.profiles.active=postgresql,smtp,gcp", "PORT=9090",
                "DB_URL=jdbc:postgresql:///scare_db", "DB_USERNAME=test-user", "DB_PASSWORD=test-only",
                "CLOUD_SQL_INSTANCE=test-project:asia-northeast3:scare-postgres", "JWT_SECRET=test-only",
                "SMTP_HOST=smtp.example.com", "SMTP_FROM=coach@example.com", "SMTP_USERNAME=test-user", "SMTP_PASSWORD=test-only")
                .run(context -> {
                    var env = context.getEnvironment();
                    var binder = org.springframework.boot.context.properties.bind.Binder.get(env);
                    var pool = binder.bind("spring.datasource.hikari",
                            org.springframework.boot.context.properties.bind.Bindable.of(com.zaxxer.hikari.HikariConfig.class)).get();
                    var properties = pool.getDataSourceProperties();
                    assertThat(properties.getProperty("socketFactory")).isEqualTo("com.google.cloud.sql.postgres.SocketFactory");
                    assertThat(Class.forName(properties.getProperty("socketFactory"))).isNotNull();
                    assertThat(properties.getProperty("cloudSqlInstance")).isEqualTo("test-project:asia-northeast3:scare-postgres");
                    assertThat(properties.getProperty("cloudSqlRefreshStrategy")).isEqualTo("lazy");
                    assertThat(properties.getProperty("sslmode")).isEqualTo("disable");
                    assertThat(pool.getMaximumPoolSize()).isEqualTo(5);
                    assertThat(env.getProperty("server.port")).isEqualTo("9090");
                    assertThat(env.getProperty("spring.flyway.enabled")).isEqualTo("true");
                    assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
                    assertThat(env.getProperty("spring.mail.host")).isEqualTo("smtp.example.com");
                    assertThat(env.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
                });
    }

    private ApplicationContextRunner config(String... properties) {
        return new ApplicationContextRunner()
                .withPropertyValues(properties)
                .withInitializer(new ConfigDataApplicationContextInitializer());
    }

    @Test
    void defaultProfileUsesPersistentPostgresqlAndLocalSmtp() {
        // Override the test task's system property to exercise actual default selection.
        config("spring.profiles.active=", "DB_URL=jdbc:postgresql://localhost/disposable",
                "DB_USERNAME=test-user", "DB_PASSWORD=test-only").run(context -> {
            var env = context.getEnvironment();
            assertThat(env.getDefaultProfiles()).containsExactly("postgresql", "mailpit-demo");
            assertThat(env.getProperty("spring.datasource.driver-class-name")).isEqualTo("org.postgresql.Driver");
            assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
            assertThat(env.getProperty("spring.flyway.enabled")).isEqualTo("true");
            assertThat(env.getProperty("scare.email-verification.resend-cooldown-enabled")).isEqualTo("true");
        });
    }

    @ParameterizedTest
    @CsvSource({"mysql,com.mysql.cj.jdbc.Driver,MySQLDialect", "postgresql,org.postgresql.Driver,PostgreSQLDialect"})
    void externalProfilesResolveEnvironmentAndCannotInheritH2Settings(String profile, String driver, String dialect) {
        config("spring.profiles.active=" + profile, "DB_URL=jdbc:" + profile + "://localhost/disposable",
                "DB_USERNAME=test-user", "DB_PASSWORD=test-only")
                .run(context -> {
                    var env = context.getEnvironment();
                    assertThat(env.getProperty("spring.datasource.url")).isEqualTo("jdbc:" + profile + "://localhost/disposable");
                    assertThat(env.getProperty("spring.datasource.username")).isEqualTo("test-user");
                    assertThat(env.getProperty("spring.datasource.password")).isEqualTo("test-only");
                    assertThat(env.getProperty("spring.datasource.driver-class-name")).isEqualTo(driver);
                    assertThat(env.getProperty("spring.jpa.database-platform")).isEqualTo("org.hibernate.dialect." + dialect);
                    assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
                    assertThat(env.getProperty("spring.h2.console.enabled")).isEqualTo("false");
                    assertThat(env.getProperty("spring.sql.init.mode")).isEqualTo("never");
                    assertThat(env.getProperty("spring.jpa.show-sql")).isEqualTo("false");
                    assertThat(env.getProperty("spring.jpa.properties.hibernate.jdbc.time_zone")).isEqualTo("UTC");
                    assertThat(Class.forName(driver)).isNotNull();
                });
    }

    @Test
    void missingCredentialsHaveNoH2Fallback() {
        config("spring.profiles.active=postgresql").run(context -> {
            // Remove host environment values to make this independent of local credentials.
            context.getEnvironment().getPropertySources().remove("systemEnvironment");
            assertThatThrownBy(() -> context.getEnvironment().getRequiredProperty("spring.datasource.url"))
                    .isInstanceOf(IllegalArgumentException.class);
        });
    }
}
