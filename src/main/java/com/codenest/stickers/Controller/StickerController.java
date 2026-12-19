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
    private void unique(String hash) {
        if (db.queryForObject("SELECT count(*) FROM stickers WHERE hash=?",Integer.class,hash)>0)
            throw new ResponseStatusException(CONFLICT,"这张表情包已存在");
    }
    @PostMapping("/stickers")
    public Map<String,Object> upload(@RequestParam MultipartFile file,@RequestParam String name,
            @RequestParam(defaultValue="") String author,@RequestParam(defaultValue="") String bio,
            @RequestParam(defaultValue="") String tags) throws IOException {
        String title=clean(name,48), by=clean(author,32), intro=clean(bio,240);
        if (title.isBlank() || file.isEmpty()) throw new ResponseStatusException(BAD_REQUEST,"请选图并起个名字");
        var items=tags(tags);
        byte[] bytes=file.getBytes();
        String hash=digest(bytes);
        unique(hash);
        Path tmp=Files.createTempFile(dir,"review-", ".tmp");
        try {
            Files.write(tmp,bytes);
            String fmt=review.check(tmp);
            String secret=UUID.randomUUID().toString();
            synchronized(this) {
                unique(hash);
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
                    return Map.of("id",id,"token",secret);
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
            @RequestParam(defaultValue="false") boolean random) {
        var items=tags(tags);
        var args=new ArrayList<Object>();
        String where=" WHERE 1=1 ";
        if (!q.isBlank()) {
            where+=" AND instr(lower(s.name||' '||s.author||' '||s.bio),lower(?))>0 ";
            args.add(clean(q,80));
        }
        if (!items.isEmpty()) {
            where+=" AND s.id IN (SELECT st.sticker FROM sticker_tags st JOIN tags t ON t.id=st.tag WHERE t.name IN ("
                    +String.join(",",Collections.nCopies(items.size(),"?"))+")) ";
            args.addAll(items);
        }
        int count=db.queryForObject("SELECT count(*) FROM stickers s"+where,Integer.class,args.toArray());
        String limit=random?" ORDER BY random() LIMIT 1":" ORDER BY s.id DESC LIMIT "+SIZE+" OFFSET "+Math.max(0L,page-1L)*SIZE;
        return Map.of("total",count,"items",db.queryForList(SELECT+where+limit,args.toArray()),
                "tags",db.queryForList("SELECT name FROM tags JOIN sticker_tags ON tag=tags.id GROUP BY tags.id ORDER BY count(*) DESC,name",String.class));
    }

    @GetMapping("/random")
    public ResponseEntity<byte[]> random(@RequestParam(defaultValue="") String tags) throws IOException {
        var items=(List<?>)list(1,"",tags,true).get("items");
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
        if (download) builder.header("Content-Disposition",ContentDisposition.attachment()
                .filename("sticker-"+id+"."+ext).build().toString());
        return builder.body(Files.readAllBytes(path(r)));
    }
    private Path authorize(long id,String key) {
        var r=row(id);
        if (!digest(key.getBytes(StandardCharsets.UTF_8)).equals(r.get("owner")))
            throw new ResponseStatusException(FORBIDDEN,"仅上传者可以管理");
        return path(r);
    }
    @PutMapping("/stickers/{id}/tags")
    public synchronized void edit(@PathVariable long id,@RequestHeader("X-Owner") String key,@RequestParam String tags) {
        authorize(id,key);
        tx.executeWithoutResult(s->replaceTags(id,tags(tags)));
    }
    @DeleteMapping("/stickers/{id}")
    public synchronized void remove(@PathVariable long id,@RequestHeader("X-Owner") String key) throws IOException {
        Path file=authorize(id,key);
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
