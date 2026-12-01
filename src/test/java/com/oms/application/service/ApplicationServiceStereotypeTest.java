package com.oms.application.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApplicationServiceStereotypeTest {

    @Test
    @DisplayName("application services carry no Spring stereotype; BeanConfig registers them")
    void shouldNotUseSpringStereotypes() {
        var scanner = new ClassPathScanningCandidateComponentProvider(true);

        List<String> stereotyped = scanner
                .findCandidateComponents(CreateOrderService.class.getPackageName())
                .stream()
                .map(candidate -> candidate.getBeanClassName())
                .toList();

        assertEquals(List.of(), stereotyped);
    }
}
