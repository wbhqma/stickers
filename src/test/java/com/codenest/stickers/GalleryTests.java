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

    @Test void botSharesGalleryAndReviewButNotManagementKeys() throws Exception {
        try (var source=new SingleConnectionDataSource("jdbc:sqlite::memory:?foreign_keys=true",true)) {
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
            var db=new JdbcTemplate(source);
            var tx=new TransactionTemplate(new DataSourceTransactionManager(source));
            var gate=new Review() {
                int calls=0;
                @Override public String check(Path path,String... fields) {
                    calls++;
                    assertTrue(Files.exists(path));
                    if (fields[2].equals("广告")) throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"广告");
                    return "png";
                }
            };
            var c=new StickerController(db,tx,gate,storage.toString());
            var one=new MockMultipartFile("file",new byte[]{1});
            var two=new MockMultipartFile("file",new byte[]{2});
            assertEquals(BAD_REQUEST,assertThrows(ResponseStatusException.class,()->
                    c.publishForBot(one,"起床","","","",false)).getStatusCode());
            assertEquals(0,gate.calls);
            assertEquals(UNPROCESSABLE_ENTITY,assertThrows(ResponseStatusException.class,()->
                    c.publishForBot(one,"起床","","广告","",true)).getStatusCode());
            assertEquals(0,c.searchForBot("","",1,8,false,"latest").get("total"));
            var created=c.publishForBot(one,"起床","小蓝","早上","猫猫,开心",true);
            assertEquals(CREATED,created.getStatusCode());
            assertNotNull(created.getHeaders().getFirst("X-Owner"));
            assertEquals(true,created.getBody().get("created"));
            assertFalse(created.getBody().containsKey("token"));
            var again=c.publishForBot(one,"覆盖","","","替换",true);
            assertEquals(OK,again.getStatusCode());
            assertEquals(false,again.getBody().get("created"));
            assertEquals(created.getBody().get("id"),again.getBody().get("id"));
            assertNull(again.getHeaders().getFirst("X-Owner"));
            assertEquals(CONFLICT,assertThrows(ResponseStatusException.class,()->
                    c.upload(one,"重发","","","")).getStatusCode());
            assertEquals(2,gate.calls);
            c.upload(two,"晚安","","","猫猫");
            var first=c.searchForBot("猫","",1,1,false,"latest");
            assertEquals(2,first.get("total"));
            assertEquals(true,first.get("hasMore"));
            var second=c.searchForBot("猫","",2,1,false,"latest");
            assertEquals(false,second.get("hasMore"));
            var found=c.searchForBot("小蓝 起床 早上 猫","开心,其他",1,8,false,"popular");
            assertEquals(1,found.get("total"));
            assertEquals(second.get("items"),found.get("items"));
            Map<?,?> hit=(Map<?,?>)((List<?>)found.get("items")).getFirst();
            assertEquals(created.getBody().get("imageUrl"),hit.get("imageUrl"));
            assertTrue(((List<?>)hit.get("tags")).containsAll(List.of("猫猫","开心")));
            assertFalse(hit.containsKey("token")||hit.containsKey("owner")||hit.containsKey("hash"));
            assertEquals(0,c.searchForBot("猫 企鹅","",1,8,false,"latest").get("total"));
            assertThrows(ResponseStatusException.class,()->c.searchForBot("","",1,25,false,"latest"));
            assertEquals(1,((List<?>)c.searchForBot("猫","",1,8,true,"latest").get("items")).size());
        }
    }

    @Test void discoveryAndDownloadRanking() throws Exception {
        try (var source=new SingleConnectionDataSource("jdbc:sqlite::memory:?foreign_keys=true",true)) {
            var schema=new ResourceDatabasePopulator(new ClassPathResource("schema.sql"));
            schema.execute(source);
            var db=new JdbcTemplate(source);
            var tx=new TransactionTemplate(new DataSourceTransactionManager(source));
            var controller=new StickerController(db,tx,new Review(),storage.toString());
            for(int id=1;id<=3;id++) {
                db.update("INSERT INTO stickers(hash,name,author,bio,format,owner) values(?,?,?,'','png','')",
                        "hash"+id,"item"+id,id==1?"A":"B");
            }
            Files.write(storage.resolve("hash1.png"), new byte[]{1});
            controller.image(1,false);
            assertEquals(0,db.queryForObject("SELECT count(*) FROM sticker_downloads",Integer.class));
            controller.image(1,true);
            controller.image(1,true);
            schema.execute(source);
            assertEquals(2,db.queryForObject("SELECT downloads FROM sticker_downloads WHERE sticker=1",Integer.class));
            assertEquals(List.of(3,2,1),ids(controller,"latest"));
            assertEquals(List.of(3,1,2),ids(controller,"discover"));
            assertEquals(List.of(1,3,2),ids(controller,"popular"));
            assertThrows(ResponseStatusException.class,()->ids(controller,"other"));
            db.update("DELETE FROM stickers WHERE id=1");
            assertEquals(0,db.queryForObject("SELECT count(*) FROM sticker_downloads",Integer.class));
        }
    }

    private List<Integer> ids(StickerController controller,String sort) {
        var rows=(List<?>)controller.list(1,"","",false,sort).get("items");
        return rows.stream().map(row->((Number)((Map<?,?>)row).get("id")).intValue()).toList();
    }

    @Test void pageAndModeration() throws Exception {
        try (var source=new SingleConnectionDataSource("jdbc:sqlite::memory:",true)) {
            new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source);
            var db=new JdbcTemplate(source);
            var tx=new TransactionTemplate(new DataSourceTransactionManager(source));
            var controller=new StickerController(db,tx,new Review() {
                @Override public String check(Path f,String... fields) {
                    assertArrayEquals(new String[]{"name","署名","简介","猫猫 开心"},fields);
                    throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"blocked");
                }
            },storage.toString());
            var file=new MockMultipartFile("file",new byte[]{1,2});
            var error=assertThrows(ResponseStatusException.class,()->controller.upload(file,"name","署名","简介","猫猫,开心"));
            assertEquals(422,error.getStatusCode().value());
            assertEquals(0,controller.list(1,"","",false,"latest").get("total"));
            try(var files=Files.list(storage)) {assertEquals(0,files.count());}
            for(int i=0;i<500;i++) {
                db.update("INSERT INTO stickers(hash,name,author,bio,format,owner) values(?,?,'','','png','')","hash"+i,"item"+i);
            }
            var ids=new HashSet<Object>();
            for(int i=1;i<=21;i++){
                long start=System.nanoTime();
                var rows=(List<?>)controller.list(i,"","",false,"latest").get("items");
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
