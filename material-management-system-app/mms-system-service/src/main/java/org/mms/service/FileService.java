package org.mms.service;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

public interface FileService {

    java.nio.file.Path resolve(String filename);

    String uploadFile(MultipartFile file) throws IOException;
}