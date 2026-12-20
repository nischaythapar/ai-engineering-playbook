package com.nischay.exchange.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nischay.exchange.service.ServiceExceptions.PartitionRecoveringException;
import com.nischay.exchange.service.ServiceExceptions.QueueFullException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;

    @RestController
    static class ThrowingController {
        @GetMapping("/test/queue-full")
        void queueFull() {
            throw new QueueFullException("ACME");
        }

        @GetMapping("/test/recovering")
        void recovering() {
            throw new PartitionRecoveringException("ACME");
        }

        @GetMapping("/test/boom")
        void boom() {
            throw new RuntimeException("sensitive internal DB detail");
        }
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void queueFullReturns429WithRetryAfterAndProblemJson() throws Exception {
        mockMvc.perform(get("/test/queue-full").header("X-Correlation-Id", "corr-429"))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.errorCode").value("INGRESS_QUEUE_FULL"))
                .andExpect(jsonPath("$.correlationId").value("corr-429"));
    }

    @Test
    void recoveringReturns503WithRetryAfter() throws Exception {
        mockMvc.perform(get("/test/recovering").header("X-Correlation-Id", "corr-503"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.errorCode").value("PARTITION_RECOVERING"))
                .andExpect(jsonPath("$.correlationId").value("corr-503"));
    }

    @Test
    void unexpectedExceptionNeverLeaksInternalDetails() throws Exception {
        mockMvc.perform(get("/test/boom").header("X-Correlation-Id", "corr-500"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.correlationId").value("corr-500"));
    }
}
