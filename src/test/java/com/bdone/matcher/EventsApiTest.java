package com.bdone.matcher;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class EventsApiTest {

    @Autowired
    MockMvc mvc;

    @Test
    void eventsEndpointReturnsTheGrouping() throws Exception {
        mvc.perform(get("/api/events"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.listings").value(27))
                .andExpect(jsonPath("$.events", hasSize(13)))
                .andExpect(jsonPath("$.events[0].startUtc").value("2026-12-11T01:30:00Z"))
                .andExpect(jsonPath("$.reviewQueue", hasSize(2)));
    }
}
