package com.codenest.stickers;

import java.nio.file.Path;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Component
public class Review {
    @Value("${gallery.python}") String python;
    private final Semaphore slots = new Semaphore(2);

    public String check(Path file) {
        if (!slots.tryAcquire()) throw new ResponseStatusException(TOO_MANY_REQUESTS,"审核繁忙，请稍后再试");
        Process p = null;
        try {
            p = new ProcessBuilder(python, "moderate.py", file.toAbsolutePath().toString())
                    .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            if (!p.waitFor(90, TimeUnit.SECONDS) || p.exitValue()!=0) throw unavailable();
            String result = new String(p.getInputStream().readAllBytes()).strip();
            return switch (result) {
                case "jpeg","png","gif","webp" -> result;
                case "INVALID" -> throw new ResponseStatusException(BAD_REQUEST,"无法解码，请使用有效的 JPG、PNG、GIF 或 WebP 图片");
                case "LIMIT" -> throw new ResponseStatusException(BAD_REQUEST,"图片尺寸或动画帧数过大，请压缩后再试");
                case "REJECT" -> throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"AI 审核未通过，图片未公开");
                default -> throw unavailable();
            };
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (java.io.IOException e) {
            throw unavailable();
        } finally {
            if (p!=null && p.isAlive()) p.destroyForcibly();
            slots.release();
        }
    }
    private ResponseStatusException unavailable() {
        return new ResponseStatusException(SERVICE_UNAVAILABLE,"AI 审核暂不可用，图片未发布");
    }
}
