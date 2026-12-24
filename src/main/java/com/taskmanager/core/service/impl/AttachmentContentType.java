package com.taskmanager.core.service.impl;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.zip.ZipFile;

final class AttachmentContentType {
    private AttachmentContentType() {}

    static String verify(MultipartFile file) {
        try {
            String detected = detect(file);
            if (detected == null || !detected.equalsIgnoreCase(file.getContentType())) {
                throw new IllegalArgumentException("File bytes do not match a permitted content type.");
            }
            return detected;
        } catch (IOException e) {
            throw new IllegalArgumentException("File content could not be verified.", e);
        }
    }

    private static String detect(MultipartFile file) throws IOException {
        byte[] prefix;
        try (var input = file.getInputStream()) {
            prefix = input.readNBytes(12);
        }
        if (starts(prefix, new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10})) return "image/png";
        if (starts(prefix, new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff})) return "image/jpeg";
        if (starts(prefix, "GIF87a") || starts(prefix, "GIF89a")) return "image/gif";
        if (prefix.length == 12 && starts(prefix, "RIFF") && starts(Arrays.copyOfRange(prefix, 8, 12), "WEBP")) {
            return "image/webp";
        }
        if (starts(prefix, "%PDF-")) return "application/pdf";
        if (starts(prefix, new byte[]{'P', 'K', 3, 4}) || starts(prefix, new byte[]{'P', 'K', 5, 6})) {
            return archiveType(file);
        }
        return isText(file) ? "text/plain" : null;
    }

    private static String archiveType(MultipartFile file) throws IOException {
        var temporary = Files.createTempFile("attachment-format-", ".zip");
        try {
            try (var input = file.getInputStream()) {
                Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING);
            }
            // Inspect the central directory without inflating any entry.
            try (var zip = new ZipFile(temporary.toFile())) {
                if (zip.getEntry("[Content_Types].xml") != null) {
                    if (zip.getEntry("word/document.xml") != null) {
                        return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
                    }
                    if (zip.getEntry("xl/workbook.xml") != null) {
                        return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                    }
                }
                return "application/zip";
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static boolean isText(MultipartFile file) throws IOException {
        try (var reader = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8.newDecoder())) {
            char[] buffer = new char[4096];
            int length;
            while ((length = reader.read(buffer)) != -1) {
                for (int i = 0; i < length; i++) {
                    char c = buffer[i];
                    if (Character.isISOControl(c) && c != '\t' && c != '\n' && c != '\r') return false;
                }
            }
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    private static boolean starts(byte[] bytes, String signature) {
        return starts(bytes, signature.getBytes(StandardCharsets.US_ASCII));
    }

    private static boolean starts(byte[] bytes, byte[] signature) {
        return bytes.length >= signature.length
                && Arrays.equals(bytes, 0, signature.length, signature, 0, signature.length);
    }
}
