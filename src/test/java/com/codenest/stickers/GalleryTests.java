package com.codenest.stickers;

import com.codenest.stickers.Controller.StickerController;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpStatus.*;

class GalleryTests {
    @TempDir Path storage;
    @Test void pageAndModeration() throws Exception {
        try (var source=new SingleConnectionDataSource("jdbc:sqlite::memory:",true)) {
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
            var db=new JdbcTemplate(source);
            var tx=new TransactionTemplate(new DataSourceTransactionManager(source));
            var controller=new StickerController(db,tx,new Review() {
                @Override public String check(Path f) {
                    throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"blocked");
                }
            },storage.toString());
            var file=new MockMultipartFile("file",new byte[]{1,2});
            var error=assertThrows(ResponseStatusException.class,()->controller.upload(file,"name","","",""));
            assertEquals(422,error.getStatusCode().value());
            assertEquals(0,controller.list(1,"","",false).get("total"));
            try(var files=Files.list(storage)) {assertEquals(0,files.count());}
            for(int i=0;i<500;i++) {
                db.update("INSERT INTO stickers(hash,name,author,bio,format,owner) values(?,?,'','','png','')","hash"+i,"item"+i);
            }
            var ids=new HashSet<Object>();
            for(int i=1;i<=21;i++){
                long start=System.nanoTime();
                var rows=(List<?>)controller.list(i,"","",false).get("items");
                long ms=(System.nanoTime()-start)/1_000_000;
                System.out.printf("Page %d: %d ms%n",i,ms);
                assertTrue(ms<1000);
                assertEquals(i==21?20:24,rows.size());
                for(Object row:rows)assertTrue(ids.add(((Map<?,?>)row).get("id")));
            }
            assertEquals(500,ids.size());
        }
    }
}
