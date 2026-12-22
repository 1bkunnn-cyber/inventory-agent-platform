package org.mms.controller;

import org.mms.exception.BusinessException;
import org.mms.service.FileService;
import org.mms.pojo.util.ResponseMessage;
import org.springframework.core.io.Resource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/file")
public class FileController {


    @Autowired
    private FileService fileService;

    @PostMapping
    public ResponseMessage<Map<String, String>> uploadFile(@RequestParam("file") MultipartFile file) {
        try {
            String fileUrl = fileService.uploadFile(file);
            Map<String, String> hash = new HashMap<>();
            hash.put("url", fileUrl);
            return ResponseMessage.success(hash);
        } catch (IOException e) {
            throw new BusinessException("文件上传失败");
        }
    }

    // 提供静态资源访问
    @GetMapping("/{filename:.+}")
    public ResponseEntity<Resource> serveFile(@PathVariable String filename) {
        Path path = fileService.resolve(filename);
        if (path == null) return ResponseEntity.notFound().build();
        Resource resource = new FileSystemResource(path);
        // 根据文件扩展名设置适当的媒体类型
        String contentType = "application/octet-stream";
        if (filename.toLowerCase().endsWith(".jpg") || filename.toLowerCase().endsWith(".jpeg")) {
            contentType = "image/jpeg";
        } else if (filename.toLowerCase().endsWith(".png")) {
            contentType = "image/png";
        } else if (filename.toLowerCase().endsWith(".mp4")) {
            contentType = "video/mp4";
        }

        return ResponseEntity.ok().header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(contentType))
                .body(resource);
    }
}
