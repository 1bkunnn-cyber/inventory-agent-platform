package org.mms.service.impl;

import lombok.RequiredArgsConstructor;
import org.mms.pojo.dto.MaterialApplicationDto;
import org.mms.pojo.request.MaterialApplicationCreateRequest;
import org.mms.repository.MaterialApplicationRepository;
import org.mms.service.MaterialApplicationService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
public class ApplicationSubmission {
    private final JdbcTemplate jdbc;
    private final MaterialApplicationService applications;
    private final MaterialApplicationRepository repository;

    private record Entry(byte[] hash, Long id) {}

    private byte[] fingerprint(MaterialApplicationCreateRequest request) {
        String reason = request.getApplyReason();
        String urgency = request.getUrgency() == null ? "普通" : request.getUrgency();
        String payload = request.getMaterialId() + ":" + request.getQuantity() + ":" +
                (reason == null ? -1 : reason.length()) + ":" + reason + ":" + urgency;
        try {
            return java.security.MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional
    public MaterialApplicationDto submit(MaterialApplicationCreateRequest request, Long actor, String key) {
        if (key == null) return applications.create(request, actor).convertToDto();
        if (!key.matches("[!-~]{1,128}")) {
            throw new ResponseStatusException(BAD_REQUEST, "请求键应为 1 至 128 个可见 ASCII 字符");
        }
        byte[] token = key.getBytes(StandardCharsets.US_ASCII);
        byte[] hash = fingerprint(request);
        // 同键提交在唯一索引处串行等待，申请和键在同一事务提交或回滚。
        jdbc.update("""
                INSERT INTO application_requests(actor_id, request_key, request_hash)
                VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE actor_id = actor_id
                """, actor, token, hash);
        Entry entry = jdbc.queryForObject("""
                SELECT request_hash, application_id FROM application_requests
                WHERE actor_id = ? AND request_key = ? FOR UPDATE
                """, (rs, row) -> new Entry(rs.getBytes(1), rs.getObject(2, Long.class)), actor, token);
        if (!Arrays.equals(hash, entry.hash())) {
            throw new ResponseStatusException(CONFLICT, "该请求键已用于不同的申请内容");
        }
        if (entry.id() != null) {
            return repository.findById(entry.id())
                    .filter(order -> actor.equals(order.getApplicant().getId()))
                    .orElseThrow(() -> new ResponseStatusException(CONFLICT, "原申请已失效，请使用新请求键"))
                    .convertToDto();
        }
        var order = applications.create(request, actor);
        int linked = jdbc.update("""
                UPDATE application_requests SET application_id = ?
                WHERE actor_id = ? AND request_key = ? AND application_id IS NULL
                """, order.getId(), actor, token);
        if (linked != 1) throw new IllegalStateException("申请关联失败");
        return order.convertToDto();
    }
}
