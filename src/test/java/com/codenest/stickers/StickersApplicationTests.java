package com.codenest.stickers;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:sqlite::memory:?foreign_keys=true","gallery.storage=target/test-storage"})
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class StickersApplicationTests {
    @Autowired JdbcTemplate db;
    @Test void createsSchema() {
        assertEquals(3, db.queryForObject("select count(*) from sqlite_master where type='table' and name in ('stickers','tags','sticker_tags')",Integer.class));
    }
}
