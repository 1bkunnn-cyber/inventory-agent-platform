package org.mms.controller;

import lombok.RequiredArgsConstructor;
import org.mms.exception.BusinessException;
import org.mms.pojo.util.ResponseMessage;
import org.mms.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/materials")
@RequiredArgsConstructor
public class InventoryReportController {
    private final CurrentUser user;
    private final JdbcTemplate jdbc;

    public record Entry(long id, long materialId, String name, long warehouseId, String sourceType,
                        long sourceId, int delta, long actorId, LocalDateTime createdAt) {}

    public record Balance(long id, String name, long actual, long expected, long opening, long delta) {}

    @GetMapping("/ledger")
    public ResponseMessage<List<Entry>> ledger(@RequestParam(value = "materialId", required = false) Long materialId,
                                               @RequestParam(value = "page", defaultValue = "1") int page,
                                               @RequestParam(value = "size", defaultValue = "20") int size) {
        user.check(user.manager());
        if (page < 1 || size < 1 || size > 100) throw new BusinessException("页码必须为正，每页限 1 到 100 条");
        long offset = (long) (page - 1) * size;
        String sql = """
                SELECT s.id, s.material_id, m.name, s.warehouse_id, s.source_type,
                       s.source_id, s.delta, s.actor_id, s.created_at
                FROM stock_movement s LEFT JOIN materials m ON m.id = s.material_id
                """ + (materialId == null ? "" : " WHERE s.material_id = ?")
                + " ORDER BY s.id DESC LIMIT ? OFFSET ?";
        Object[] args = materialId == null ? new Object[]{size, offset} : new Object[]{materialId, size, offset};
        return ResponseMessage.success(jdbc.query(sql, (rs, row) -> new Entry(
                rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getLong(4), rs.getString(5),
                rs.getLong(6), rs.getInt(7), rs.getLong(8), rs.getTimestamp(9).toLocalDateTime()), args));
    }

    @GetMapping("/reconciliation")
    public ResponseMessage<List<Balance>> reconciliation() {
        user.check(user.manager());
        return ResponseMessage.success(jdbc.query("""
                SELECT r.id, r.name, r.actual, r.expected, COALESCE(b.quantity, 0)
                FROM stock_reconciliation r LEFT JOIN opening_balance b ON b.material_id = r.id
                ORDER BY CASE WHEN r.actual <> r.expected THEN 0 ELSE 1 END, r.id
                """, (rs, row) -> new Balance(rs.getLong(1), rs.getString(2), rs.getLong(3),
                rs.getLong(4), rs.getLong(5), rs.getLong(4) - rs.getLong(5))));
    }
}
