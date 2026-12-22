package org.mms.service.impl;

import org.mms.exception.BusinessException;
import org.mms.security.CurrentUser;
import org.mms.service.FileService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.*;
import java.util.Arrays;
import java.util.UUID;

@Service
public class FileServiceImpl implements FileService {
    private final Path root;
    private final CurrentUser actor;

    public FileServiceImpl(@Value("${file.upload-dir}") String directory, CurrentUser actor) {
        root = Path.of(directory).toAbsolutePath().normalize();
        this.actor = actor;
    }

    @Override
    public Path resolve(String filename) {
        if (filename == null || !filename.matches("[a-f0-9-]{36}[.](jpg|png|mp4)")) return null;
        Path target = root.resolve(filename);
        return Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) ? target : null;
    }

    @Override
    public String uploadFile(MultipartFile file) throws IOException {
        actor.check(actor.has("/news-manage") || actor.has("/announcement-manage"));
        if (file.isEmpty() || file.getSize() > 20L * 1024 * 1024) {
            throw new BusinessException("文件为空或超过20MB");
        }
        byte[] header;
        try (var input = file.getInputStream()) {
            header = input.readNBytes(12);
        }
        String extension = detect(header);
        String name = UUID.randomUUID() + extension;
        Files.createDirectories(root);
        try (var input = file.getInputStream()) {
            Files.copy(input, root.resolve(name));
        }
        return "/api/file/" + name;
    }

    private static String detect(byte[] h) {
        if (h.length == 12) {
            if (Arrays.equals(Arrays.copyOf(h, 8), new byte[]{-119,80,78,71,13,10,26,10})) return ".png";
            if (h[0] == -1 && h[1] == -40 && h[2] == -1) return ".jpg";
            if (h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p'
                    && (h[8] == 'i' && h[9] == 's' && h[10] == 'o'
                    || h[8] == 'm' && h[9] == 'p' && h[10] == '4')) return ".mp4";
        }
        throw new BusinessException("仅允许 JPEG、PNG 或 MP4");
    }
}
