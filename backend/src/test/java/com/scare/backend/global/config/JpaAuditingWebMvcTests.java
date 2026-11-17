package com.scare.backend.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.junit.jupiter.api.Assertions.*;

@WebMvcTest(JpaAuditingWebMvcTests.TestController.class)
@Import(JpaAuditingWebMvcTests.TestController.class)
class JpaAuditingWebMvcTests {

    @Autowired private ApplicationContext context;

    @Test
    void mvcSliceStartsWithoutJpaAuditingOrEntityManagerFactory() {
        assertNotNull(context.getBean(TestController.class));
        assertFalse(context.containsBean("jpaAuditingHandler"));
        assertFalse(context.containsBean("entityManagerFactory"));
        assertTrue(context.getBeansOfType(JpaConfig.class).isEmpty());
    }

    @RestController
    static class TestController {
        @GetMapping("/auditing-slice-test")
        String test() {
            return "ok";
        }
    }
}
