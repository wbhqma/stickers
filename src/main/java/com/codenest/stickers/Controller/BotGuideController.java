package com.codenest.stickers.Controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BotGuideController {
    // Localized browsers may otherwise guess the system encoding for plain text.
    @GetMapping(value="/llms.txt", produces="text/plain;charset=UTF-8")
    public String guide() throws IOException {
        return new ClassPathResource("static/llms.txt").getContentAsString(StandardCharsets.UTF_8);
    }
}
