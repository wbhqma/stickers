package com.codenest.stickers.Controller;

import com.codenest.stickers.Review;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.security.*;
import java.util.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
public class StickerController {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Review review;
    private final Path dir;
    private static final int SIZE=24;
    private static final String SELECT="""
        SELECT s.id,s.name,s.author,s.bio,s.format,
        coalesce((SELECT group_concat(t.name,',') FROM sticker_tags st
        JOIN tags t ON t.id=st.tag WHERE st.sticker=s.id),'') AS tags FROM stickers s
        """;
    public StickerController(JdbcTemplate db, TransactionTemplate tx, Review review,
                             @Value("${gallery.storage}") String path) throws IOException {
        this.db=db;
        this.tx=tx;
        this.review=review;
        dir=Files.createDirectories(Path.of(path));
    }

    private static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static String clean(String value,int max) {
        String s=value.strip();
        if (s.length()>max || s.matches("(?s).*[\\p{Cc}&&[^\\n\\r]].*"))
            throw new ResponseStatusException(BAD_REQUEST,"文字过长或含控制字符");
        return s;
    }
    private static List<String> tags(String raw) {
        var list=Arrays.stream(clean(raw,160).split("[,，\\s]+")).filter(s->!s.isBlank())
                .map(s->clean(s,16)).distinct().toList();
        if (list.size()>8) throw new ResponseStatusException(BAD_REQUEST,"最多添加 8 个标签");
        return list;
    }
    private void replaceTags(long id,List<String> items) {
        db.update("DELETE FROM sticker_tags WHERE sticker=?",id);
        for (String t:items) {
            db.update("INSERT OR IGNORE INTO tags(name) VALUES(?)",t);
            db.update("INSERT INTO sticker_tags SELECT ?,id FROM tags WHERE name=?",id,t);
        }
        db.update("DELETE FROM tags WHERE NOT EXISTS(SELECT 1 FROM sticker_tags WHERE tag=tags.id)");
    }
    private record Saved(long id, String token) {}

    private Saved existing(String hash) {
        var ids=db.queryForList("SELECT id FROM stickers WHERE hash=?",Long.class,hash);
        return ids.isEmpty()?null:new Saved(ids.getFirst(),null);
    }
    @PostMapping("/stickers")
    public Map<String,Object> upload(@RequestParam MultipartFile file,@RequestParam String name,
            @RequestParam(defaultValue="") String author,@RequestParam(defaultValue="") String bio,
            @RequestParam(defaultValue="") String tags) throws IOException {
        Saved result=save(file,name,author,bio,tags);
        if (result.token()==null) throw new ResponseStatusException(CONFLICT,"这张表情包已存在");
        return Map.of("id",result.id(),"token",result.token());
    }

    @PostMapping(value="/bot/stickers",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String,Object>> publishForBot(
            @RequestParam MultipartFile file,@RequestParam String name,
            @RequestParam(defaultValue="") String author,@RequestParam(defaultValue="") String bio,
            @RequestParam(defaultValue="") String tags,@RequestParam(defaultValue="false") boolean publish)
            throws IOException {
        if (!publish) throw new ResponseStatusException(BAD_REQUEST,"请确认用户同意公开分享，再提交 publish=true");
        Saved result=save(file,name,author,bio,tags);
        boolean created=result.token()!=null;
        var response=ResponseEntity.status(created?CREATED:OK).cacheControl(CacheControl.noStore());
        // A bot can keep this header in its private storage, outside the model's conversation.
        if (created) response.header("X-Owner",result.token());
        String image="/api/images/"+result.id();
        return response.body(Map.of("id",result.id(),"created",created,"imageUrl",image,
                "downloadUrl",image+"?download=true"));
    }

    private Saved save(MultipartFile file,String name,String author,String bio,String tags) throws IOException {
        String title=clean(name,48), by=clean(author,32), intro=clean(bio,240);
        if (title.isBlank() || file.isEmpty()) throw new ResponseStatusException(BAD_REQUEST,"请选图并起个名字");
        var items=tags(tags);
        byte[] bytes=file.getBytes();
        String hash=digest(bytes);
        Saved duplicate=existing(hash);
        if (duplicate!=null) return duplicate;
        Path tmp=Files.createTempFile(dir,"review-", ".tmp");
        try {
            Files.write(tmp,bytes);
            String fmt=review.check(tmp,title,by,intro,String.join(" ",items));
            String secret=UUID.randomUUID().toString();
            synchronized(this) {
                duplicate=existing(hash);
                if (duplicate!=null) return duplicate;
                Path target=dir.resolve(hash+"."+fmt);
                Files.move(tmp,target,StandardCopyOption.REPLACE_EXISTING);
                try {
                    Long id=tx.execute(status->{
                        db.update("INSERT INTO stickers(hash,name,author,bio,format,owner) VALUES(?,?,?,?,?,?)",
                                hash,title,by,intro,fmt,digest(secret.getBytes(StandardCharsets.UTF_8)));
                        long key=db.queryForObject("SELECT id FROM stickers WHERE hash=?",Long.class,hash);
                        replaceTags(key,items);
                        return key;
                    });
                    return new Saved(id,secret);
                } catch (RuntimeException e) {
                    Files.deleteIfExists(target);
                    throw e;
                }
            }
        } finally { Files.deleteIfExists(tmp); }
    }

    @GetMapping("/stickers")
    public Map<String,Object> list(@RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="") String q,@RequestParam(defaultValue="") String tags,
            @RequestParam(defaultValue="false") boolean random,
            @RequestParam(defaultValue="latest") String sort) {
        var found=find(page,SIZE,q,tags,random,sort,false);
        return Map.of("total",found.total(),"items",found.items(),
                "tags",db.queryForList("SELECT name FROM tags JOIN sticker_tags ON tag=tags.id GROUP BY tags.id ORDER BY count(*) DESC,name",String.class));
    }

    @GetMapping("/bot/stickers")
    public Map<String,Object> searchForBot(@RequestParam(defaultValue="") String q,
            @RequestParam(defaultValue="") String tags,@RequestParam(defaultValue="1") int page,
            @RequestParam(defaultValue="8") int limit,@RequestParam(defaultValue="false") boolean random,
            @RequestParam(defaultValue="latest") String sort) {
        if (page<1 || limit<1 || limit>SIZE)
            throw new ResponseStatusException(BAD_REQUEST,"页码从 1 开始，每页 1 至 24 张");
        var found=find(page,limit,q,tags,random,sort,true);
        for (var item:found.items()) {
            String path="/api/images/"+item.get("id");
            String names=(String)item.get("tags");
            item.put("tags",names.isEmpty()?List.of():List.of(names.split(",")));
            item.put("imageUrl",path);
            item.put("downloadUrl",path+"?download=true");
        }
        return Map.of("total",found.total(),"items",found.items(),"page",random?1:page,
                "hasMore",!random && (long)page*limit<found.total());
    }

    private record Results(int total,List<Map<String,Object>> items) {}

    private Results find(int page,int limit,String q,String tags,boolean random,String sort,boolean splitWords) {
        var items=tags(tags);
        var args=new ArrayList<Object>();
        String where=" WHERE 1=1 ";
        String query=clean(q,80);
        if (!query.isBlank()) {
            String[] terms=splitWords?query.split("(?U)\\s+"):new String[]{query};
            if (terms.length>8) throw new ResponseStatusException(BAD_REQUEST,"最多组合 8 个关键词");
            for (String term:terms) {
                where+="""
                    AND (instr(lower(s.name||' '||s.author||' '||s.bio),lower(?))>0
                      OR EXISTS (SELECT 1 FROM sticker_tags st JOIN tags t ON st.tag=t.id
                                 WHERE st.sticker=s.id AND instr(lower(t.name),lower(?))>0))
                    """;
                args.add(term);
                args.add(term);
            }
        }
        if (!items.isEmpty()) {
            where+=" AND s.id IN (SELECT st.sticker FROM sticker_tags st JOIN tags t ON t.id=st.tag WHERE t.name IN ("
                    +String.join(",",Collections.nCopies(items.size(),"?"))+")) ";
            args.addAll(items);
        }
        int count=db.queryForObject("SELECT count(*) FROM stickers s"+where,Integer.class,args.toArray());
        String order=switch (sort) {
            case "discover" -> "row_number() OVER (PARTITION BY s.author ORDER BY s.id DESC), s.id DESC";
            case "latest" -> "s.id DESC";
            case "popular" -> "coalesce((SELECT downloads FROM sticker_downloads WHERE sticker=s.id),0) DESC, s.id DESC";
            default -> throw new ResponseStatusException(BAD_REQUEST,"未知排序方式");
        };
        String paging=random?" ORDER BY random() LIMIT 1":" ORDER BY "+order+" LIMIT "+limit+" OFFSET "+Math.max(0L,page-1L)*limit;
        return new Results(count,db.queryForList(SELECT+where+paging,args.toArray()));
    }

    @GetMapping("/random")
    public ResponseEntity<byte[]> random(@RequestParam(defaultValue="") String tags) throws IOException {
        var items=(List<?>)list(1,"",tags,true,"latest").get("items");
        if (items.isEmpty()) throw new ResponseStatusException(NOT_FOUND,"没有匹配的图片");
        return image(((Number)((Map<?,?>)items.getFirst()).get("id")).longValue(),false);
    }
    private Map<String,Object> row(long id) {
        var rows=db.queryForList("SELECT * FROM stickers WHERE id=?",id);
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND,"图片不存在");
        return rows.getFirst();
    }
    private Path path(Map<String,Object> r) {
        return dir.resolve(r.get("hash")+"."+r.get("format"));
    }
    @GetMapping("/images/{id}")
    public ResponseEntity<byte[]> image(@PathVariable long id,@RequestParam(defaultValue="false") boolean download) throws IOException {
        var r=row(id);
        String ext=r.get("format").toString();
        var builder=ResponseEntity.ok().contentType(MediaType.parseMediaType("image/"+ext))
                .header("X-Content-Type-Options","nosniff").cacheControl(CacheControl.noCache());
        byte[] bytes=Files.readAllBytes(path(r));
        if (download) {
            builder.header("Content-Disposition",ContentDisposition.attachment()
                    .filename("sticker-"+id+"."+ext).build().toString());
            db.update("""
                INSERT INTO sticker_downloads(sticker,downloads)
                SELECT id,1 FROM stickers WHERE id=? AND hash=?
                ON CONFLICT(sticker) DO UPDATE SET downloads=downloads+1
                """,id,r.get("hash"));
        }
        return builder.body(bytes);
    }
    private Map<String,Object> authorize(long id,String key) {
        var r=row(id);
        if (!digest(key.getBytes(StandardCharsets.UTF_8)).equals(r.get("owner")))
            throw new ResponseStatusException(FORBIDDEN,"仅上传者可以管理");
        return r;
    }
    @PutMapping("/stickers/{id}/tags")
    public void edit(@PathVariable long id,@RequestHeader("X-Owner") String key,@RequestParam String tags) {
        var sticker=authorize(id,key);
        var items=tags(tags);
        // Scan the whole combination, including text shared between the picture and new tags.
        review.check(path(sticker),(String)sticker.get("name"),(String)sticker.get("author"),
                (String)sticker.get("bio"),String.join(" ",items));
        synchronized(this) {
            authorize(id,key);
            tx.executeWithoutResult(s->replaceTags(id,items));
        }
    }
    @DeleteMapping("/stickers/{id}")
    public synchronized void remove(@PathVariable long id,@RequestHeader("X-Owner") String key) throws IOException {
        Path file=path(authorize(id,key));
        tx.executeWithoutResult(s->{
            replaceTags(id,List.of());
            db.update("DELETE FROM stickers WHERE id=?",id);
        });
        Files.deleteIfExists(file);
    }
}

@RestControllerAdvice
class ErrorMessages {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<?> reason(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("error",e.getReason()));
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<?> size() {
        return ResponseEntity.status(413).body(Map.of("error","请上传不超过 10 MB 的图片"));
    }
}
