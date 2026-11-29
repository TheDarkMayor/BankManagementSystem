package com.banking;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
public abstract class BaseIntegrationTest {

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",            () -> "jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1");
        registry.add("spring.datasource.driver-class-name", () -> "org.h2.Driver");
        registry.add("spring.jpa.hibernate.ddl-auto",     () -> "create-drop");
        registry.add("spring.jpa.database-platform",      () -> "org.hibernate.dialect.H2Dialect");
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.H2Dialect");
        registry.add("spring.sql.init.mode",              () -> "never");
        // Set H2 lock timeout per connection so SELECT FOR UPDATE doesn't
        // block indefinitely when contended (H2 default: wait forever).
        registry.add("spring.datasource.hikari.connectionInitSql", () -> "SET LOCK_TIMEOUT 2000");
    }
}