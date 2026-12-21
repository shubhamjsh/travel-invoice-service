package com.navan.travel;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HealthControllerTest {
    private final DataSource pool = mock(DataSource.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new HealthController(pool)).build();

    @Test
    void reportsUpOnlyWhileConnectionIsValid() throws Exception {
        var connection = mock(Connection.class);
        when(pool.getConnection()).thenReturn(connection);
        when(connection.isValid(2)).thenReturn(true, false);

        mvc.perform(get("/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/health")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"));
        verify(connection, times(2)).close();
    }

    @Test
    void unavailableDatabaseReturnsOnlyDownStatus() throws Exception {
        when(pool.getConnection()).thenThrow(new SQLException("internal connection details"));
        mvc.perform(get("/health")).andExpect(status().isServiceUnavailable())
                .andExpect(content().string("{\"status\":\"DOWN\"}"));
    }
}
